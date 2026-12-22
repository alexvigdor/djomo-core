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

import java.io.StringReader;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.testng.Assert;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.Models;
import com.bigcloud.djomo.annotation.Property;
import com.bigcloud.djomo.api.Field;
import com.bigcloud.djomo.api.ObjectModel;
import com.bigcloud.djomo.object.ObjectModelFactory;

/**
 * Edge-case tests for the record model, comparing the JDK 24+ generated model
 * (active under the MRJAR on JDK 24+) against the literal reflective
 * {@link com.bigcloud.djomo.object.RecordModel} in every environment.
 *
 * <p>
 * Each fixture is exercised two ways:
 * <ol>
 * <li>the default {@link Models} (generated on JDK 24+ under the MRJAR),</li>
 * <li>a dedicated {@link ObjectModelFactory} (always the literal reflective
 * model).</li>
 * </ol>
 * The fixture shapes cover: all primitive components, all reference
 * components, mixed components, a 100-component record spanning three 32-bit
 * mask words in the generated strongly typed maker ({@link BigRecord}),
 * aliased components via {@link Property}, and nontrivial generic component
 * types. The distinction between an absent component and an explicitly null
 * component is checked on both the primitive and reference sides.
 */
public class RecordModelEdgeTest {

	/** All eight primitive types as components. */
	public record AllPrimitives(boolean b, byte by, short s, int i, long l, float f,
			double d, char c) {
	}

	/** Only reference components. */
	public record AllRefs(String str, List<String> list, Map<String, String> map,
			Integer boxed, AllPrimitives nested) {
	}

	/** Mixed primitive and reference components. */
	public record Mixed(int i, String str, long l, List<String> list, boolean b,
			Map<String, Integer> map) {
	}

	/** Components with aliases, including a high-character alias. */
	public record Aliased(@Property(value = "renamed", alias = { "ren", "délé" }) String prop,
			int other) {
	}

	/** Components with nontrivial generic types. */
	public record Generic(List<String> strings, Map<String, List<Integer>> nested,
			List<Map<String, String>> maps) {
	}

	private static final List<Class<?>> FIXTURES = List.of(AllPrimitives.class, AllRefs.class,
			Mixed.class, Aliased.class, Generic.class, BigRecord.class);

	/**
	 * A Models instance using the literal reflective factory for the record
	 * fixtures, so every test can compare against a known-reflective model in
	 * any environment.
	 */
	private static Models literalModels() {
		ObjectModelFactory factory = new ObjectModelFactory();
		var builder = Models.builder().factory(AllPrimitives.class, factory);
		for (Class<?> type : FIXTURES) {
			builder = builder.factory(type, factory);
		}
		return builder.build();
	}

	private static ObjectModel<?> model(Models models, Class<?> type) {
		return (ObjectModel<?>) models.get(type);
	}

	/** Runs the action, returning the throwable it threw, or null. */
	private static Throwable capture(Runnable action) {
		try {
			action.run();
			return null;
		} catch (Throwable t) {
			return t;
		}
	}

	/** The primitive component names of {@link AllPrimitives}, in order. */
	private static final List<String> PRIMITIVE_NAMES = List.of("b", "by", "s", "i", "l", "f",
			"d", "c");

	/** Canonical values for the AllPrimitives components, keyed by component name. */
	private static Map<String, Object> primitiveValues() {
		Map<String, Object> values = new TreeMap<>();
		values.put("b", Boolean.TRUE);
		values.put("by", (byte) 7);
		values.put("s", (short) 300);
		values.put("i", 42);
		values.put("l", 1234567890123L);
		values.put("f", 1.5f);
		values.put("d", 2.5d);
		values.put("c", Character.valueOf('x'));
		return values;
	}

	/** Value provider for BigRecord: c0..c69 are ints, c70..c99 are Strings. */
	private static Object bigRecordValue(String key) {
		int index = Integer.parseInt(key.substring(1));
		if (index < 70) {
			return Integer.valueOf(index + 1);
		}
		return "s" + index;
	}

	/** Fills every field of a fresh maker except the skipped key, then makes. */
	private static Object makeMissing(Models models, Class<?> type, String skip,
			java.util.function.Function<String, Object> valueFor) {
		ObjectModel<?> m = model(models, type);
		Object maker = m.maker();
		for (Field f : m.fields()) {
			String key = String.valueOf(f.key());
			if (!key.equals(skip)) {
				f.set(maker, valueFor.apply(key));
			}
		}
		return m.make(maker);
	}

	/** Fills every field of a fresh maker, then makes. */
	private static Object makeFull(Models models, Class<?> type,
			java.util.function.Function<String, Object> valueFor) {
		return makeMissing(models, type, null, valueFor);
	}

	/** Reads back every field value from an instance, keyed by field key. */
	private static Map<String, Object> readBack(ObjectModel<?> m, Object instance) {
		Map<String, Object> values = new TreeMap<>();
		for (Field f : m.fields()) {
			values.put(String.valueOf(f.key()), f.get(instance));
		}
		return values;
	}

	/**
	 * All primitive components: the full round trip must produce value-equal
	 * instances with identical field readbacks in both environments, exercising
	 * every primitive mutator (unboxing of each wrapper type).
	 */
	@Test
	public void testAllPrimitivesRoundTrip() {
		Map<String, Object> expected = primitiveValues();
		Map<String, Object> genRead = null;
		Map<String, Object> litRead = null;
		for (Models models : List.of(new Models(), literalModels())) {
			ObjectModel<?> m = model(models, AllPrimitives.class);
			Object maker = m.maker();
			for (Map.Entry<String, Object> e : expected.entrySet()) {
				m.getField(e.getKey()).set(maker, e.getValue());
			}
			Object instance = m.make(maker);
			Map<String, Object> read = readBack(m, instance);
			Assert.assertEquals(read, expected, "field readback mismatch");
			if (genRead == null) {
				genRead = read;
			} else {
				litRead = read;
			}
		}
		Assert.assertEquals(genRead, litRead, "generated and reflective readback must match");
	}

	/**
	 * Missing primitive components: omitting any one primitive component must
	 * make make() throw on both models. For BigRecord this loops over all 70
	 * primitives, covering all three 32-bit mask words and the word boundaries
	 * at bits 31/32 and 63/64.
	 */
	@Test
	public void testMissingPrimitiveThrowsBoth() {
		for (Models models : List.of(new Models(), literalModels())) {
			for (String name : PRIMITIVE_NAMES) {
				Throwable t = capture(
						() -> makeMissing(models, AllPrimitives.class, name, primitiveValues()::get));
				Assert.assertNotNull(t, "omitting " + name + " must fail on make()");
				Assert.assertTrue(t instanceof RuntimeException,
						"omitting " + name + " must throw RuntimeException but got " + t);
			}
			// BigRecord: every primitive component omission must fail.
			for (int i = 0; i < 70; i++) {
				String name = "c" + i;
				Throwable t = capture(() -> makeMissing(models, BigRecord.class, name,
						RecordModelEdgeTest::bigRecordValue));
				Assert.assertNotNull(t, "omitting " + name + " must fail on make()");
				Assert.assertTrue(t instanceof RuntimeException,
						"omitting " + name + " must throw RuntimeException but got " + t);
			}
		}
	}

	/**
	 * Explicit null primitive components: setting a primitive component to null
	 * must throw on both models, with the same exception class (the field
	 * mutator layer wraps mutator failures identically in both paths).
	 */
	@Test
	public void testExplicitNullPrimitiveThrowsBoth() {
		for (Models models : List.of(new Models(), literalModels())) {
			ObjectModel<?> m = model(models, AllPrimitives.class);
			for (String name : PRIMITIVE_NAMES) {
				Object maker = m.maker();
				Throwable setT = capture(() -> m.getField(name).set(maker, null));
				if (setT != null) {
					// int/long/double/float/boolean have unboxing mutators that
					// reject null at set time.
					Assert.assertTrue(setT instanceof RuntimeException,
							"setting " + name + " to null must throw RuntimeException but got " + setT);
				} else {
					// byte/short/char use boxed mutators that accept null; the
					// failure must then surface at make() time, never silently.
					Throwable makeT = capture(() -> m.make(maker));
					Assert.assertNotNull(makeT,
							"a null " + name + " component must fail make()");
					Assert.assertTrue(makeT instanceof RuntimeException,
							"null " + name + " must fail make() with RuntimeException but got " + makeT);
				}
			}
		}
		// The set-time exception classes must agree between the two environments.
		Throwable genT = capture(() -> nullFieldSetOn(new Models()));
		Throwable litT = capture(() -> nullFieldSetOn(literalModels()));
		Assert.assertNotNull(genT);
		Assert.assertNotNull(litT);
		Assert.assertEquals(genT.getClass(), litT.getClass(),
				"null primitive set must throw the same class on both models");
	}

	private static void nullFieldSetOn(Models models) {
		model(models, AllPrimitives.class).getField("i").set(null, null);
	}

	/**
	 * Reference components: absent components produce null (not defaults), an
	 * explicitly null component is indistinguishable from an absent one, and
	 * the fully populated instances are value-equal across environments.
	 */
	@Test
	public void testAllRefsAbsentVsExplicitNull() {
		Object genEmpty = null;
		Object litEmpty = null;
		for (Models models : List.of(new Models(), literalModels())) {
			ObjectModel<?> m = model(models, AllRefs.class);
			// Absent reference components: all null, both models agree.
			Object emptyInstance = m.make(m.maker());
			Map<String, Object> nulls = new TreeMap<>();
			for (Field f : m.fields()) {
				nulls.put(String.valueOf(f.key()), null);
			}
			Assert.assertEquals(readBack(m, emptyInstance), nulls,
					"absent reference components must read back as null");
			// Explicit null is indistinguishable from absent.
			Object maker = m.maker();
			for (Field f : m.fields()) {
				f.set(maker, null);
			}
			Object explicitNullInstance = m.make(maker);
			Assert.assertEquals(explicitNullInstance, emptyInstance,
					"explicit null components must match absent components");
			Assert.assertEquals(readBack(m, explicitNullInstance), nulls);
			if (genEmpty == null) {
				genEmpty = emptyInstance;
			} else {
				litEmpty = emptyInstance;
			}
		}
		Assert.assertEquals(genEmpty, litEmpty);
		// Full population round trip, including a nested record component.
		Map<String, Object> genRead = null;
		Map<String, Object> litRead = null;
		for (Models models : List.of(new Models(), literalModels())) {
			ObjectModel<?> m = model(models, AllRefs.class);
			Object maker = m.maker();
			m.getField("str").set(maker, "str");
			m.getField("list").set(maker, List.of("a", "b"));
			m.getField("map").set(maker, Map.of("k", "v"));
			m.getField("boxed").set(maker, Integer.valueOf(5));
			m.getField("nested").set(maker, new AllPrimitives(true, (byte) 1, (short) 2, 3, 4L,
					1.5f, 2.5d, 'z'));
			Object instance = m.make(maker);
			Map<String, Object> read = readBack(m, instance);
			if (genRead == null) {
				genRead = read;
			} else {
				litRead = read;
			}
		}
		Assert.assertEquals(genRead, litRead, "generated and reflective readback must match");
	}

	/**
	 * Aliased components resolve identically on both models: the canonical
	 * name, the ASCII alias and the high-character alias all find the field,
	 * and JSON parsing by canonical name round trips equally.
	 */
	@Test
	public void testAliasedComponentsResolve() {
		List<String> queries = List.of("renamed", "ren", "délé");
		Map<String, String> genKeys = null;
		Map<String, String> litKeys = null;
		for (Models models : List.of(new Models(), literalModels())) {
			ObjectModel<?> m = model(models, Aliased.class);
			Map<String, String> keys = new TreeMap<>();
			for (String query : queries) {
				Field f = m.getField(query);
				keys.put(query, f == null ? null : String.valueOf(f.key()));
			}
			if (genKeys == null) {
				genKeys = keys;
			} else {
				litKeys = keys;
			}
		}
		Assert.assertEquals(genKeys, litKeys, "alias resolution must match between models");
		for (String query : queries) {
			Assert.assertNotNull(genKeys.get(query), "query '" + query + "' must resolve");
		}
		// JSON round trip with the canonical key.
		for (Models models : List.of(new Models(), literalModels())) {
			Json json = new Json(models);
			Aliased parsed = json.fromString("{\"renamed\":\"v\",\"other\":9}", Aliased.class);
			Assert.assertEquals(parsed.prop(), "v");
			Assert.assertEquals(parsed.other(), 9);
		}
	}

	/**
	 * Nontrivial generic component types parse and round trip identically on
	 * both models.
	 */
	@Test
	public void testGenericComponentsParse() {
		String jsonText = "{\"strings\":[\"a\",\"b\"],\"nested\":{\"k\":[1,2],\"empty\":[]},"
				+ "\"maps\":[{\"m\":\"v\"},{\"n\":\"w\"}]}";
		Object genInstance = null;
		Object litInstance = null;
		for (Models models : List.of(new Models(), literalModels())) {
			Json json = new Json(models);
			Generic parsed = json.fromString(jsonText, Generic.class);
			Assert.assertEquals(parsed.strings(), List.of("a", "b"));
			Assert.assertEquals(parsed.nested(), Map.of("k", List.of(1, 2), "empty", List.of()));
			Assert.assertEquals(parsed.maps(), List.of(Map.of("m", "v"), Map.of("n", "w")));
			// Maker round trip with equivalent values must produce an equal record.
			ObjectModel<?> m = model(models, Generic.class);
			Object maker = m.maker();
			m.getField("strings").set(maker, List.of("a", "b"));
			m.getField("nested").set(maker, Map.of("k", List.of(1, 2), "empty", List.of()));
			m.getField("maps").set(maker, List.of(Map.of("m", "v"), Map.of("n", "w")));
			Object instance = m.make(maker);
			Assert.assertEquals(instance, parsed);
			if (genInstance == null) {
				genInstance = instance;
			} else {
				litInstance = instance;
			}
		}
		Assert.assertEquals(genInstance, litInstance);
	}

	/**
	 * The 100-component record: the generated strongly typed maker tracks
	 * primitives in 32-bit mask words. Every primitive omission must throw on
	 * both models (covering bits 31/32 and 63/64 word boundaries), every
	 * reference omission must succeed with a null, and the full population
	 * must produce value-equal instances.
	 */
	@Test
	public void testBigRecordBitmask() {
		Map<String, Object> expected = new TreeMap<>();
		for (int i = 0; i < 100; i++) {
			expected.put("c" + i, bigRecordValue("c" + i));
		}
		Map<String, Object> genRead = null;
		Map<String, Object> litRead = null;
		for (Models models : List.of(new Models(), literalModels())) {
			Object instance = makeFull(models, BigRecord.class, RecordModelEdgeTest::bigRecordValue);
			Map<String, Object> read = readBack(model(models, BigRecord.class), instance);
			Assert.assertEquals(read, expected, "full BigRecord readback mismatch");
			if (genRead == null) {
				genRead = read;
			} else {
				litRead = read;
			}
		}
		Assert.assertEquals(genRead, litRead, "generated and reflective readback must match");
		Models genModels = new Models();
		Models litModels = literalModels();
		for (Models models : List.of(genModels, litModels)) {
			// Primitive omissions: all 70 must fail (3 mask words, boundaries
			// at bits 31/32 and 63/64 included in the loop).
			for (int i = 0; i < 70; i++) {
				String name = "c" + i;
				Throwable t = capture(() -> makeMissing(models, BigRecord.class, name,
						RecordModelEdgeTest::bigRecordValue));
				Assert.assertNotNull(t, "omitting " + name + " must fail on make()");
				Assert.assertTrue(t instanceof RuntimeException);
			}
		}
		// Reference omissions: all 30 must succeed with a null component, and
		// the generated and reflective models must produce equal instances for
		// each identical omission.
		for (int i = 70; i < 100; i++) {
			String name = "c" + i;
			Object genInstance = makeMissing(genModels, BigRecord.class, name,
					RecordModelEdgeTest::bigRecordValue);
			Object litInstance = makeMissing(litModels, BigRecord.class, name,
					RecordModelEdgeTest::bigRecordValue);
			Assert.assertNull(model(genModels, BigRecord.class).getField(name).get(genInstance),
					"omitted reference component " + name + " must be null");
			Assert.assertEquals(genInstance, litInstance,
					"omitting " + name + " must produce equal instances on both models");
		}
	}

	/**
	 * Mixed components parse identically on both models.
	 */
	@Test
	public void testMixedComponentsParse() {
		String jsonText = "{\"i\":1,\"str\":\"a\",\"l\":2,\"list\":[\"x\"],\"b\":true,"
				+ "\"map\":{\"k\":3}}";
		Object genInstance = null;
		Object litInstance = null;
		for (Models models : List.of(new Models(), literalModels())) {
			Json json = new Json(models);
			Mixed parsed = json.fromString(jsonText, Mixed.class);
			Assert.assertEquals(parsed.i(), 1);
			Assert.assertEquals(parsed.str(), "a");
			Assert.assertEquals(parsed.l(), 2L);
			Assert.assertEquals(parsed.list(), List.of("x"));
			Assert.assertTrue(parsed.b());
			Assert.assertNotNull(parsed.map());
			if (genInstance == null) {
				genInstance = parsed;
			} else {
				litInstance = parsed;
			}
		}
		Assert.assertEquals(genInstance, litInstance);
	}

	/**
	 * Guard against silent fallback: when running on JDK 24+ with the djomo
	 * classes loaded from the multi-release jar (the failsafe environment),
	 * the record fixtures must resolve to generated model subclasses with
	 * strongly typed makers, and the generated make() must still accept a
	 * legacy Object[] maker exactly as the reflective model does. Under
	 * surefire (or any pre-JDK 24 run) generation is inert and there is
	 * nothing to assert.
	 */
	@Test
	public void testGeneratedModelsActiveUnderMrJar() {
		boolean fromJar = false;
		try {
			var location = Json.class.getProtectionDomain().getCodeSource().getLocation();
			fromJar = location != null && String.valueOf(location).endsWith(".jar");
		} catch (SecurityException ignored) {
		}
		if (Runtime.version().feature() < 24 || !fromJar) {
			return;
		}
		Models models = new Models();
		for (Class<?> type : FIXTURES) {
			String name = model(models, type).getClass().getSimpleName();
			Assert.assertTrue(name.startsWith("DjomoModel_"),
					"expected a generated model subclass for " + type + " but got " + name);
			// The generated record maker is strongly typed, not an Object[].
			Assert.assertFalse(model(models, type).maker() instanceof Object[],
					"expected a typed maker for " + type);
		}
		// The generated make() must still accept a legacy Object[] maker, and
		// produce the same instance as the typed maker path.
		ObjectModel<?> bigModel = model(models, BigRecord.class);
		Object[] args = new Object[100];
		for (int i = 0; i < 100; i++) {
			args[i] = bigRecordValue("c" + i);
		}
		Object fromLegacy = bigModel.make(args);
		Object maker = bigModel.maker();
		for (int i = 0; i < 100; i++) {
			bigModel.getField("c" + i).set(maker, args[i]);
		}
		Assert.assertEquals(bigModel.make(maker), fromLegacy);
	}
}