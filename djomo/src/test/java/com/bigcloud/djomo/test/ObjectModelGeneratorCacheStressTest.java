/*******************************************************************************
 * Copyright 2026 Alex Vigdor
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *******************************************************************************/
package com.bigcloud.djomo.test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.testng.Assert;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.Models;
import com.bigcloud.djomo.api.Field;
import com.bigcloud.djomo.api.ObjectModel;

/**
 * Stress tests for the static cache in the JDK 24+ specialization of
 * {@link com.bigcloud.djomo.object.ObjectModelGenerator}: the
 * {@code RECORD_MAKERS} ClassValue, which caches generated strongly typed
 * record makers keyed by Class, and the hidden model/maker classes that the
 * generator defines by binary name.
 *
 * <p>
 * The scenarios under test:
 * <ol>
 * <li>repeated model construction for the same class,</li>
 * <li>concurrent generation of the same model,</li>
 * <li>different class loaders defining classes with the same binary name,</li>
 * <li>model creation after an earlier generation failure.</li>
 * </ol>
 *
 * <p>
 * The cache-sensitive assertions (generated model classes being active, typed
 * record makers) are gated on the MRJAR being loaded on JDK 24+, matching the
 * convention of the other generator tests; the behavioral stress runs in every
 * environment and also exercises the literal fallback path.
 */
public class ObjectModelGeneratorCacheStressTest {

	/** Canonical field values for {@link CacheProbeRecord}, keyed by name. */
	private static Map<String, Object> probeValues() {
		return Map.of("a", "a-value", "b", 7, "c", "c-value");
	}

	/**
	 * True when the JDK 24+ generator should be active: JDK 24+ with the djomo
	 * classes loaded from the multi-release jar (the failsafe environment).
	 */
	private static boolean generatorActive() {
		if (Runtime.version().feature() < 24) {
			return false;
		}
		try {
			var location = Json.class.getProtectionDomain().getCodeSource().getLocation();
			return location != null && String.valueOf(location).endsWith(".jar");
		} catch (SecurityException ignored) {
			return false;
		}
	}

	private static ObjectModel<?> model(Models models, Class<?> type) {
		return (ObjectModel<?>) models.get(type);
	}

	private static TreeSet<String> keys(ObjectModel<?> model) {
		TreeSet<String> keys = new TreeSet<>();
		for (Field field : model.fields()) {
			keys.add(String.valueOf(field.key()));
		}
		return keys;
	}

	/** The defining loader of a class, as a string, for diagnostic messages. */
	private static String loaderOf(Class<?> type) {
		ClassLoader loader = type.getClassLoader();
		return loader == null ? "bootstrap" : loader.toString();
	}

	/**
	 * Full maker/make round trip through the model: every registered field
	 * writes into a fresh maker, make() produces an instance of
	 * {@code expectedType}, and every field reads back its value.
	 */
	private static void verifyRoundTrip(ObjectModel<?> model, Class<?> expectedType,
			Map<String, Object> values, String tag) {
		Object maker = model.maker();
		Assert.assertNotNull(maker, tag + ": maker() must not return null");
		for (Field field : model.fields()) {
			String key = String.valueOf(field.key());
			Assert.assertTrue(values.containsKey(key),
					tag + ": unexpected field key '" + key + "'");
			field.set(maker, values.get(key));
		}
		Object instance = model.make(maker);
		Assert.assertNotNull(instance, tag + ": make() must produce an instance");
		Assert.assertTrue(expectedType == instance.getClass(),
				tag + ": make() produced " + instance.getClass().getName() + " from loader "
						+ loaderOf(instance.getClass()) + " but expected " + expectedType.getName()
						+ " from loader " + loaderOf(expectedType));
		for (Field field : model.fields()) {
			String key = String.valueOf(field.key());
			Assert.assertEquals(field.get(instance), values.get(key),
					tag + ": field '" + key + "'");
		}
	}

	/**
	 * Scenario 1: repeated model construction for the same class. Every
	 * construction (shared factory cache, or a fresh Models instance that
	 * re-runs the generator) must produce a fully functional model, with no
	 * degradation or cross-contamination across constructions.
	 */
	@Test
	public void testRepeatedConstructionSameClass() {
		boolean active = generatorActive();
		Models shared = new Models();
		Map<String, Object> values = probeValues();
		TreeSet<String> expectedKeys = new TreeSet<>(values.keySet());
		for (int i = 0; i < 250; i++) {
			ObjectModel<?> model = model(shared, CacheProbeRecord.class);
			Assert.assertEquals(keys(model), expectedKeys, "iteration " + i);
			verifyRoundTrip(model, CacheProbeRecord.class, values, "shared iteration " + i);
			if (i % 25 == 0) {
				// A fresh Models re-runs generation from scratch: a new hidden
				// model class each time. All must be observationally identical.
				ObjectModel<?> fresh = model(new Models(), CacheProbeRecord.class);
				Assert.assertEquals(keys(fresh), expectedKeys, "fresh iteration " + i);
				verifyRoundTrip(fresh, CacheProbeRecord.class, values, "fresh iteration " + i);
				if (active) {
					Assert.assertTrue(fresh.getClass().getSimpleName().startsWith("DjomoModel_"),
							"expected a generated model subclass but got "
									+ fresh.getClass().getName());
				}
			}
		}
	}

	/**
	 * Scenario 2: concurrent generation of the same model. Many threads race
	 * on the same record type through a shared Models instance and through
	 * fresh ones, stressing the ClassValue compute-once path, the hidden
	 * class definition, and the static maker cache under contention.
	 */
	@Test
	public void testConcurrentGenerationSameModel() throws Exception {
		boolean active = generatorActive();
		Map<String, Object> values = probeValues();
		TreeSet<String> expectedKeys = new TreeSet<>(values.keySet());
		ConcurrentLinkedQueue<Throwable> failures = new ConcurrentLinkedQueue<>();
		Models shared = new Models();
		int threadCount = 8;
		int iterations = 250;
		CountDownLatch ready = new CountDownLatch(threadCount);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(threadCount);
		List<Future<?>> futures = new ArrayList<>();
		try {
			for (int t = 0; t < threadCount; t++) {
				futures.add(pool.submit(() -> {
					try {
						ready.countDown();
						start.await();
						for (int i = 0; i < iterations; i++) {
							try {
								ObjectModel<?> model = model(shared, CacheProbeRecord.class);
								Assert.assertEquals(keys(model), expectedKeys);
								verifyRoundTrip(model, CacheProbeRecord.class, values,
										"concurrent thread");
								if (i % 50 == 0) {
									ObjectModel<?> fresh = model(new Models(),
											CacheProbeRecord.class);
									verifyRoundTrip(fresh, CacheProbeRecord.class, values,
											"concurrent fresh");
								}
							} catch (Throwable e) {
								failures.add(e);
								return;
							}
						}
					} catch (Throwable e) {
						failures.add(e);
					}
				}));
			}
			Assert.assertTrue(ready.await(30, TimeUnit.SECONDS), "threads did not start");
			start.countDown();
			for (Future<?> future : futures) {
				future.get(120, TimeUnit.SECONDS);
			}
		} finally {
			pool.shutdownNow();
			Assert.assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS),
					"thread pool did not terminate");
		}
		Assert.assertTrue(failures.isEmpty(),
				"concurrent generation failures: " + failures);
		if (active) {
			ObjectModel<?> model = model(shared, CacheProbeRecord.class);
			Assert.assertFalse(model.maker() instanceof Object[],
					"expected a typed maker under the MRJAR");
		}
	}

	/**
	 * Scenario 3: different class loaders defining classes with the same
	 * binary name. The static ClassValue cache is keyed by Class identity, and
	 * the generated hidden classes reference the record by binary name, so a
	 * model for a loader-defined class must produce instances of that loader's
	 * class - never another loader's (or the application's) same-named class.
	 */
	@Test
	public void testSameBinaryNameDifferentClassLoaders() throws Exception {
		byte[] fixtureBytes = fixtureClassBytes(CacheProbeRecord.class);
		String binaryName = CacheProbeRecord.class.getName();
		Class<?> classA = new BinaryNameLoader(binaryName, fixtureBytes)
				.loadClass(binaryName, true);
		Class<?> classB = new BinaryNameLoader(binaryName, fixtureBytes)
				.loadClass(binaryName, true);
		// Sanity: the two loaders produced distinct, same-named classes that
		// differ from the application loader's own copy of the fixture.
		Assert.assertNotEquals(classA, classB, "loaders must define distinct classes");
		Assert.assertEquals(classA.getName(), classB.getName());
		Assert.assertEquals(classA.getName(), binaryName);

		Models models = new Models();
		ObjectModel<?> modelA = model(models, classA);
		ObjectModel<?> modelB = model(models, classB);
		TreeSet<String> expectedKeys = new TreeSet<>(probeValues().keySet());
		Assert.assertEquals(keys(modelA), expectedKeys, "model for loader A");
		Assert.assertEquals(keys(modelB), expectedKeys, "model for loader B");

		Map<String, Object> values = probeValues();
		// Each model must produce instances of its own loader's class.
		verifyRoundTrip(modelA, classA, values, "loader A");
		verifyRoundTrip(modelB, classB, values, "loader B");
		// The models coexist without cross-contaminating the shared cache.
		verifyRoundTrip(modelA, classA, values, "loader A recheck");
		verifyRoundTrip(modelB, classB, values, "loader B recheck");
	}

	/**
	 * Scenario 3 (bean variant): the same cross-loader scenario for a bean
	 * type, whose fields go through the JDK 24+ {@code FieldGenerator} rather
	 * than the record maker path. The generated BeanField hidden classes must
	 * never bind field access to another loader's same-named class.
	 */
	@Test
	public void testSameBinaryNameDifferentClassLoadersBean() throws Exception {
		byte[] fixtureBytes = fixtureClassBytes(CacheProbeBean.class);
		String binaryName = CacheProbeBean.class.getName();
		Class<?> classA = new BinaryNameLoader(binaryName, fixtureBytes)
				.loadClass(binaryName, true);
		Class<?> classB = new BinaryNameLoader(binaryName, fixtureBytes)
				.loadClass(binaryName, true);
		Assert.assertNotEquals(classA, classB, "loaders must define distinct classes");
		Assert.assertEquals(classA.getName(), binaryName);

		Models models = new Models();
		ObjectModel<?> modelA = model(models, classA);
		ObjectModel<?> modelB = model(models, classB);
		TreeSet<String> expectedKeys = new TreeSet<>(probeValues().keySet());
		Assert.assertEquals(keys(modelA), expectedKeys, "model for bean loader A");
		Assert.assertEquals(keys(modelB), expectedKeys, "model for bean loader B");

		Map<String, Object> values = probeValues();
		verifyRoundTrip(modelA, classA, values, "bean loader A");
		verifyRoundTrip(modelB, classB, values, "bean loader B");
		verifyRoundTrip(modelA, classA, values, "bean loader A recheck");
		verifyRoundTrip(modelB, classB, values, "bean loader B recheck");

		// The application loader's own copy must keep working as well.
		ObjectModel<?> appModel = model(models, CacheProbeBean.class);
		Assert.assertEquals(keys(appModel), expectedKeys, "model for app bean");
		verifyRoundTrip(appModel, CacheProbeBean.class, values, "bean app copy");
	}

	/**
	 * The compiled bytes of a fixture class, as the application loader sees
	 * them, for redefinition in test class loaders.
	 */
	private static byte[] fixtureClassBytes(Class<?> fixture) throws Exception {
		String resource = fixture.getName().replace('.', '/') + ".class";
		try (InputStream in = fixture.getClassLoader()
				.getResourceAsStream(resource)) {
			Assert.assertNotNull(in, "fixture class resource not found: " + resource);
			return in.readAllBytes();
		}
	}

	/**
	 * A class loader that defines exactly one named class from the given bytes,
	 * delegating everything else to the application loader. Two independent
	 * instances define two distinct Class objects with the same binary name.
	 */
	private static final class BinaryNameLoader extends ClassLoader {
		private final String binaryName;
		private final byte[] bytes;

		BinaryNameLoader(String binaryName, byte[] bytes) {
			super(ObjectModelGeneratorCacheStressTest.class.getClassLoader());
			this.binaryName = binaryName;
			this.bytes = bytes;
		}

		@Override
		protected Class<?> loadClass(String name, boolean resolve)
				throws ClassNotFoundException {
			if (name.equals(binaryName)) {
				Class<?> loaded = findLoadedClass(name);
				if (loaded == null) {
					loaded = defineClass(name, bytes, 0, bytes.length);
				}
				if (resolve) {
					resolveClass(loaded);
				}
				return loaded;
			}
			return super.loadClass(name, resolve);
		}
	}

	/**
	 * Scenario 4: model creation after an earlier generation failure. The
	 * local bean class below cannot be generated on JDK 24+ (its constructor
	 * and constant descriptors are not representable outside its enclosing
	 * block), so every attempt fails inside the generator and falls back to
	 * the literal model. Repeated failures interleaved with successful
	 * generation must leave the static cache and the generator healthy.
	 */
	@Test
	public void testModelCreationAfterGenerationFailure() {
		boolean active = generatorActive();
		Class<?> failingType = localBeanType();
		Map<String, Object> beanValues = Map.of("a", "a-value", "b", "b-value");
		Map<String, Object> values = probeValues();
		TreeSet<String> expectedKeys = new TreeSet<>(values.keySet());
		for (int round = 0; round < 3; round++) {
			for (int i = 0; i < 25; i++) {
				String tag = "round " + round + " iteration " + i;
				// Generation fails for this type; the literal model must still
				// be fully functional.
				ObjectModel<?> failingModel = model(new Models(), failingType);
				verifyRoundTrip(failingModel, failingType, beanValues, tag + " failing");
				if (active) {
					Assert.assertFalse(failingModel.getClass().getSimpleName()
							.startsWith("DjomoModel_"),
							tag + ": expected the literal model after a generation failure, but got "
									+ failingModel.getClass().getName());
				}
				// The failure must not corrupt state for other types: record
				// generation keeps working between failures.
				ObjectModel<?> recordModel = model(new Models(), CacheProbeRecord.class);
				Assert.assertEquals(keys(recordModel), expectedKeys, tag);
				verifyRoundTrip(recordModel, CacheProbeRecord.class, values, tag + " record");
				if (active) {
					Assert.assertTrue(recordModel.getClass().getSimpleName()
							.startsWith("DjomoModel_"),
							tag + ": expected a generated model subclass but got "
									+ recordModel.getClass().getName());
					Assert.assertFalse(recordModel.maker() instanceof Object[],
							tag + ": expected a typed record maker after a failure");
				}
			}
		}
	}

	/**
	 * A local bean class: accessible only within {@link #localBeanType()}, so
	 * the JDK 24+ generator cannot reflectively construct it or describe its
	 * type, and generation deterministically fails on JDK 24+. On earlier
	 * JDKs the generator is inert and the literal model is used either way.
	 */
	private static Class<?> localBeanType() {
		class LocalBean {
			public String a;
			public String b;

			public LocalBean() {
			}
		}
		return LocalBean.class;
	}
}