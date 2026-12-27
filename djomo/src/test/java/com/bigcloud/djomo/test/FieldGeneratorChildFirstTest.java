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
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import org.testng.Assert;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;

/**
 * Loader-delegation tests for the JDK 24+ FieldGenerator class loader check
 * (resolvesByName in com.bigcloud.djomo.object.FieldGenerator).
 *
 * <p>
 * The check must ask whether the binary name of a referenced type resolves,
 * through the loader that defines the generated hidden class, to the very
 * Class object the model references. It must not presume a delegation
 * direction: child-first loaders (web application containers, hot-deploy
 * environments, OSGi) define their own copies of classes that also exist in a
 * parent loader. A parent-chain walk over the defining loader's ancestors
 * cannot see that: it finds the modeled class's loader among the defining
 * loader's ancestors and concludes the name resolves, while name resolution
 * through a child-first defining loader actually yields the child's own
 * copy - a distinct, incompatible Class - producing ClassCastException on
 * every field access. The identity check (Class.forName by name through the
 * defining loader, compared by reference) correctly rejects the type and falls
 * back to the reflective path.
 *
 * <p>
 * Reproducing the child-first topology requires loading a shadow copy of the
 * whole djomo stack in a custom child-first loader: that copy's BeanModel /
 * FieldGenerator then treat the shadow loader as the defining loader for
 * generated fields. The modeled bean is a separate child-first copy defined
 * in an unnamed-module loader (FixtureLoader), distinct from both the
 * application loader's copy and the shadow loader's copy of the same binary
 * name. A parent-chain check presumes the defining loader's ancestors provide
 * the modeled class and generates field classes that bind to the shadow
 * loader's copy - every field access then throws ClassCastException. The
 * identity check sees that name resolution through the defining loader yields
 * a different Class, refuses generation, and the reflective path keeps the
 * model fully functional.
 *
 * <p>
 * The generated-path assertions are gated on the
 * JDK 24+ generator being active (MRJAR, failsafe environment), matching the
 * convention of the other generator tests; the behavioral round trip runs in
 * every environment.
 */
public class FieldGeneratorChildFirstTest {

	/**
	 * A model for a child-first, unnamed-module copy of a bean, built through
	 * a child-first shadow copy of the whole djomo stack, must remain fully
	 * functional: the field classes must fall back to the reflective path
	 * rather than bind to the shadow loader's copy of the bean.
	 */
	@Test
	public void testChildFirstShadowCopyIsNotBoundToForeignClass() throws Exception {
		String beanName = CacheProbeBean.class.getName();
		byte[] beanBytes = fixtureClassBytes(CacheProbeBean.class);
		try (FixtureLoader fixture = new FixtureLoader(FieldGeneratorChildFirstTest.class.getClassLoader(),
				beanName, beanBytes);
				ShadowLoader shadow = new ShadowLoader(djomoCodeSource(), fixture, beanName, beanBytes)) {
			// Sanity: the fixture loader and the shadow loader each define their
			// own copy of the modeled bean, distinct from one another and from
			// the application loader's copy of the same binary name.
			Class<?> fixtureBean = fixture.loadClass(beanName);
			Class<?> shadowBean = shadow.loadClass(beanName);
			Assert.assertNotSame(fixtureBean, CacheProbeBean.class,
					"the fixture loader must define a distinct copy of the bean");
			Assert.assertNotSame(shadowBean, fixtureBean,
					"the shadow loader must define a distinct copy of the bean");
			Assert.assertEquals(fixtureBean.getName(), beanName);
			Assert.assertEquals(shadowBean.getName(), beanName);
			Assert.assertSame(fixtureBean.getClassLoader(), fixture);
			Assert.assertSame(shadowBean.getClassLoader(), shadow);

			Class<?> shadowModelsClass = shadow.loadClass("com.bigcloud.djomo.Models");
			Assert.assertSame(shadowModelsClass.getClassLoader(), shadow);
			Class<?> shadowFieldGenerator = shadow.loadClass("com.bigcloud.djomo.object.FieldGenerator");
			Assert.assertSame(shadowFieldGenerator.getClassLoader(), shadow);

			Object shadowModels = newShadowModels(shadowModelsClass, shadow);
			Map<String, Object> values = probeValues();

			// The model for the fixture loader's copy of the bean, built through
			// the child-first copy of djomo: the defining loader for generated
			// fields is the shadow loader, which resolves the bean's binary name
			// to its own copy - a different, incompatible Class. Field generation
			// must be refused and the reflective path used.
			Object appModel = getModel(shadowModelsClass, shadowModels, fixtureBean);
			verifyFieldRoundTrip(appModel, shadow, fixtureBean.getDeclaredConstructor().newInstance(), values,
					"fixture-copy model");
			if (generatorActive()) {
				assertNoGeneratedFields(fieldsOf(appModel, shadow), "fixture-copy model through child-first djomo");
			}

			// The shadow loader's own copy of the bean is consistent end to end:
			// name resolution through the defining loader binds to the shadow
			// loader's copy, so the generated path is safe here in every
			// environment (and must keep working).
			Object shadowModel = getModel(shadowModelsClass, shadowModels, shadowBean);
			Object shadowInstance = shadowBean.getDeclaredConstructor().newInstance();
			verifyFieldRoundTrip(shadowModel, shadow, shadowInstance, values, "shadow-copy model");
		}
	}

	/**
	 * The compiled bytes of a fixture class, as the application loader sees
	 * them, for redefinition in a test class loader.
	 */
	private static byte[] fixtureClassBytes(Class<?> fixture) throws Exception {
		String resource = fixture.getName().replace('.', '/') + ".class";
		try (InputStream in = fixture.getClassLoader().getResourceAsStream(resource)) {
			Assert.assertNotNull(in, "fixture class resource not found: " + resource);
			return in.readAllBytes();
		}
	}

	/**
	 * The djomo code source location: the multi-release jar under failsafe,
	 * the class directory under surefire. Both work as URLClassLoader roots.
	 */
	private static URL djomoCodeSource() {
		try {
			URL location = Json.class.getProtectionDomain().getCodeSource().getLocation();
			Assert.assertNotNull(location, "djomo code source location must not be null");
			return location;
		} catch (SecurityException e) {
			throw new RuntimeException(e);
		}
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

	private static Map<String, Object> probeValues() {
		Map<String, Object> values = new LinkedHashMap<>();
		values.put("a", "a-value");
		values.put("b", 7);
		values.put("c", "c-value");
		return values;
	}

	/**
	 * A child-first loader that defines its own copy of exactly one named class
	 * (the modeled bean) in an unnamed module, delegating everything else to
	 * its parent. The defined copy is distinct from every other copy of the
	 * same binary name, which is what makes the loader-check topology
	 * discriminating: name resolution through any loader that treats this
	 * loader as an ancestor but delegates child-first sees a different Class.
	 */
	private static final class FixtureLoader extends URLClassLoader {
		private final Map<String, byte[]> local = new HashMap<>();

		FixtureLoader(ClassLoader parent, String shadowedName, byte[] shadowedBytes) {
			super(new URL[0], parent);
			local.put(shadowedName, shadowedBytes);
		}

		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			synchronized (getClassLoadingLock(name)) {
				Class<?> loaded = findLoadedClass(name);
				if (loaded == null) {
					byte[] bytes = local.get(name);
					if (bytes != null) {
						loaded = defineClass(name, bytes, 0, bytes.length);
					} else {
						loaded = super.loadClass(name, resolve);
					}
				}
				if (resolve) {
					resolveClass(loaded);
				}
				return loaded;
			}
		}
	}

	/**
	 * A child-first loader for the djomo stack: classes in the djomo main
	 * packages are defined by this loader itself (from the djomo code source),
	 * and the named fixture class is defined from the application loader's
	 * bytes, shadowing every other copy of that binary name. Everything else
	 * delegates to the fixture loader, parent-first.
	 */
	private static final class ShadowLoader extends URLClassLoader {
		private final Map<String, byte[]> local = new HashMap<>();

		ShadowLoader(URL codeSource, ClassLoader parent, String shadowedName, byte[] shadowedBytes) {
			super(new URL[] { codeSource }, parent);
			local.put(shadowedName, shadowedBytes);
		}

		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			synchronized (getClassLoadingLock(name)) {
				Class<?> loaded = findLoadedClass(name);
				if (loaded == null) {
					byte[] bytes = local.get(name);
					if (bytes != null) {
						loaded = defineClass(name, bytes, 0, bytes.length);
					} else if (name.startsWith("com.bigcloud.djomo.")
							&& !name.startsWith("com.bigcloud.djomo.test.")) {
						// Child-first for the djomo stack itself: never let the
						// parent loader supply these classes, or the shadow copy
						// would split across loaders.
						loaded = findClass(name);
					} else {
						loaded = super.loadClass(name, resolve);
					}
				}
				if (resolve) {
					resolveClass(loaded);
				}
				return loaded;
			}
		}
	}

	/** Construct the shadow copy of Models (varargs ModelFactory... ctor). */
	private static Object newShadowModels(Class<?> shadowModelsClass, ClassLoader shadow) throws Exception {
		Class<?> shadowModelFactory = Class.forName("com.bigcloud.djomo.api.ModelFactory", true, shadow);
		Object emptyFactories = Array.newInstance(shadowModelFactory, 0);
		Constructor<?> ctor = shadowModelsClass.getConstructor(emptyFactories.getClass());
		return ctor.newInstance(emptyFactories);
	}

	/** models.get(type) on the shadow Models instance. */
	private static Object getModel(Class<?> shadowModelsClass, Object shadowModels, Class<?> type) throws Exception {
		Method get = shadowModelsClass.getMethod("get", Class.class);
		Object model = get.invoke(shadowModels, type);
		Assert.assertNotNull(model, "model must not be null for " + type.getName());
		return model;
	}

	/** The model's fields, via the shadow loader's public ObjectModel interface. */
	private static Collection<Object> fieldsOf(Object model, ClassLoader shadow) throws Exception {
		Class<?> shadowObjectModel = Class.forName("com.bigcloud.djomo.api.ObjectModel", true, shadow);
		@SuppressWarnings("unchecked")
		Collection<Object> fields = (Collection<Object>) shadowObjectModel.getMethod("fields").invoke(model);
		return fields;
	}

	/**
	 * Full field round trip through a model obtained from the shadow stack:
	 * every field is written with its probe value on a fresh instance and read
	 * back. Field methods are invoked through the shadow loader's public Field
	 * interface, since the implementing classes are package-private.
	 */
	private static void verifyFieldRoundTrip(Object model, ClassLoader shadow, Object target,
			Map<String, Object> values, String tag) throws Exception {
		Class<?> shadowField = Class.forName("com.bigcloud.djomo.api.Field", true, shadow);
		Method keyMethod = shadowField.getMethod("key");
		Method getMethod = shadowField.getMethod("get", Object.class);
		Method setMethod = shadowField.getMethod("set", Object.class, Object.class);
		int checked = 0;
		for (Object field : fieldsOf(model, shadow)) {
			String key = String.valueOf(keyMethod.invoke(field));
			Object expected = values.get(key);
			Assert.assertTrue(values.containsKey(key), tag + ": unexpected field key '" + key + "'");
			setMethod.invoke(field, target, expected);
			Object actual = getMethod.invoke(field, target);
			Assert.assertEquals(actual, expected, tag + ": field '" + key + "'");
			checked++;
		}
		Assert.assertEquals(checked, values.size(), tag + ": field count");
	}

	/**
	 * When the generator is active, the fields of the fixture-copy model must
	 * use the reflective path: generated field classes would resolve the bean's
	 * binary name through the shadow loader and bind to the shadow loader's
	 * copy of the bean.
	 */
	private static void assertNoGeneratedFields(Collection<Object> fields, String tag) {
		for (Object field : fields) {
			Assert.assertFalse(field.getClass().getSimpleName().contains("DjomoField"),
					tag + ": expected the reflective path for fields of a foreign-loader "
							+ "modeled type, but got " + field.getClass().getName());
		}
	}
}