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
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import org.testng.Assert;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.Models;
import com.bigcloud.djomo.annotation.Property;
import com.bigcloud.djomo.api.Field;
import com.bigcloud.djomo.api.ObjectModel;
import com.bigcloud.djomo.internal.CharArraySequence;
import com.bigcloud.djomo.object.BeanModel;
import com.bigcloud.djomo.object.BuilderModel;
import com.bigcloud.djomo.object.ObjectModelFactory;
import com.bigcloud.djomo.object.RecordModel;

/**
 * Parity tests for the JDK 24+ dynamic object model generator
 * (com.bigcloud.djomo.object.ObjectModelGenerator, JEP 416 class-file
 * API). The generated BeanModel, RecordModel and BuilderModel subclasses must
 * be observationally equivalent to the literal models with respect to
 * {@code getField}: the same keys resolve, the same queries return null.
 *
 * <p>
 * Each shape below is exercised two ways:
 * <ol>
 * <li>the default {@link Models} (generated on JDK 24+ under the MRJAR),</li>
 * <li>a dedicated factory (the same models under any JDK).</li>
 * </ol>
 * Parity is asserted by comparing the resolved key of
 * {@code getField} for every registered key (as {@link String} and
 * {@link CharArraySequence} queries) and for a battery of adversarial queries
 * (unknown keys, prefixes, extensions, case differences, control characters,
 * characters above decimal 126, and the empty key).
 */
public class ObjectModelGeneratorParityTest {

	// Bean shape. Registered keys: a, ab, ac, xy, yz, abd, abcde, plus the
	// @Property-renamed prop (value "renamed", with alias "ren").
	public static class PubBean {
		public String a;
		public String ab;
		public String ac;
		public String xy;
		public String yz;
		public String abd;
		public String abcde;
		@Property(value = "renamed", alias = { "ren" })
		public String prop;
	}

	// Record shape with the same key layout.
	public record PubRecord(String a, String ab, String ac, String xy, String yz,
			String abd, String abcde, @Property(value = "renamed", alias = { "ren" }) String prop) {
	}

	// Builder shape: the builder's single-arg setters define the field names.
	public static class BuilderShape {
		private String a;
		private String ab;
		private String ac;
		private String xy;
		private String yz;
		private String abd;
		private String abcde;
		private String prop;

		public static Builder builder() {
			return new BuilderShape.Builder();
		}

		public static class Builder {
			private final BuilderShape shape = new BuilderShape();

			public Builder setA(String value) {
				shape.a = value;
				return this;
			}

			public Builder setAb(String value) {
				shape.ab = value;
				return this;
			}

			public Builder setAc(String value) {
				shape.ac = value;
				return this;
			}

			public Builder setXy(String value) {
				shape.xy = value;
				return this;
			}

			public Builder setYz(String value) {
				shape.yz = value;
				return this;
			}

			public Builder setAbd(String value) {
				shape.abd = value;
				return this;
			}

			public Builder setAbcde(String value) {
				shape.abcde = value;
				return this;
			}

			public Builder setProp(String value) {
				shape.prop = value;
				return this;
			}

			public BuilderShape build() {
				return shape;
			}
		}
	}

	/**
	 * A Models instance using a dedicated factory for the test types. The
	 * factory is registered for the test types only, so all other types
	 * (including Object) keep their built-in models.
	 */
	private static Models literalModels() {
		ObjectModelFactory factory = new ObjectModelFactory();
		return Models.builder()
				.factory(PubBean.class, factory)
				.factory(PubRecord.class, factory)
				.factory(BuilderShape.class, factory)
				.build();
	}

	@SuppressWarnings("unchecked")
	private static ObjectModel<?> objectModel(Models models, Class<?> type) {
		return (ObjectModel<?>) models.get(type);
	}

	/** The resolved key string of a field, or null when the field is null. */
	private static String keyOf(Field field) {
		return field == null ? null : String.valueOf(field.key());
	}

	/**
	 * Compares getField behavior between the generated (or default) model and
	 * the literal model for every registered key and every adversarial query.
	 */
	private static void assertGetFieldParity(Class<?> type) {
		Models generated = new Models();
		Models literal = literalModels();
		ObjectModel<?> genModel = objectModel(generated, type);
		ObjectModel<?> litModel = objectModel(literal, type);
		// The same set of keys is registered on both models.
		TreeSet<String> genKeys = new TreeSet<>();
		for (Field f : genModel.fields()) {
			genKeys.add(String.valueOf(f.key()));
		}
		TreeSet<String> litKeys = new TreeSet<>();
		for (Field f : litModel.fields()) {
			litKeys.add(String.valueOf(f.key()));
		}
		Assert.assertEquals(genKeys, litKeys, "registered key sets must match for " + type);
		Assert.assertFalse(genKeys.isEmpty(), "expected registered keys for " + type);
		// Every registered key resolves identically, both as String and as
		// CharArraySequence (the generated fast path).
		List<CharSequence> queries = new ArrayList<>(genKeys);
		for (String key : genKeys) {
			queries.add(new CharArraySequence(key.toCharArray()));
		}
		// Adversarial queries: unknown, prefix, extension, case difference,
		// control character, characters above 126 (the super-delegation path),
		// and the empty key.
		queries.add("");
		queries.add("b");
		queries.add("abc");
		queries.add("abcdef");
		queries.add("AB");
		queries.add("A");
		queries.add("a\u0001");
		queries.add("\u0001");
		queries.add("\u00e9");
		queries.add("abc\u00e9");
		queries.add("\u00e9abc");
		queries.add("renam\u00e9d");
		queries.add("zzz");
		queries.add("xyzw");
		for (CharSequence query : queries) {
			Field genField = genModel.getField(query);
			Field litField = litModel.getField(query);
			Assert.assertEquals(keyOf(genField), keyOf(litField),
					"getField parity broken for " + type + " key '" + query + "'");

		}
	}

	@Test
	public void testBeanGetFieldParity() {
		assertGetFieldParity(PubBean.class);
	}

	@Test
	public void testRecordGetFieldParity() {
		assertGetFieldParity(PubRecord.class);
	}

	@Test
	public void testBuilderGetFieldParity() {
		assertGetFieldParity(BuilderShape.class);
	}

	/**
	 * End-to-end smoke test: parsing into the shapes must work identically
	 * with the generated and literal models.
	 */
	@Test
	public void testParseRoundTripParity() {
		String jsonText = "{\"a\":\"1\",\"ab\":\"2\",\"ac\":\"3\",\"xy\":\"4\",\"yz\":\"5\","
				+ "\"abd\":\"6\",\"abcde\":\"7\",\"renamed\":\"8\"}";
		for (Models models : List.of(new Models(), literalModels())) {
			Json json = new Json(models);
			PubBean bean = json.read(new StringReader(jsonText), PubBean.class);
			Assert.assertEquals(bean.a, "1");
			Assert.assertEquals(bean.ab, "2");
			Assert.assertEquals(bean.ac, "3");
			Assert.assertEquals(bean.xy, "4");
			Assert.assertEquals(bean.yz, "5");
			Assert.assertEquals(bean.abd, "6");
			Assert.assertEquals(bean.abcde, "7");
			Assert.assertEquals(bean.prop, "8");
			PubRecord record = json.read(new StringReader(jsonText), PubRecord.class);
			Assert.assertEquals(record.a(), "1");
			Assert.assertEquals(record.abcde(), "7");
			Assert.assertEquals(record.prop(), "8");
			BuilderShape built = json.read(new StringReader(jsonText), BuilderShape.class);
			Assert.assertNotNull(built);
		}
	}

	/**
	 * Guard against silent fallback: when running on JDK 24+ with the djomo
	 * classes loaded from the multi-release jar (the failsafe environment),
	 * the three shapes must resolve to generated model subclasses. In other
	 * environments (pre-JDK 24, or surefire's class-directory run) the
	 * generation is inert and there is nothing to assert.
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
		for (Class<?> type : List.of(PubBean.class, PubRecord.class, BuilderShape.class)) {
			String name = objectModel(models, type).getClass().getSimpleName();
			Assert.assertTrue(name.startsWith("DjomoModel_"),
					"expected a generated model subclass for " + type + " but got " + name);
		}
	}

	/**
	 * The maker()/make() round trip must work for all three shapes: every
	 * registered field writes into the maker created by maker(), and make()
	 * produces the populated instance. Under the MRJAR on JDK 24+ the record
	 * maker is the generated strongly typed maker class; elsewhere it is the
	 * inherited Object[] maker. Both must behave identically to the caller.
	 */
	@Test
	public void testMakerMakeRoundTrip() {
		Models models = new Models();
		for (Class<?> type : List.of(PubBean.class, PubRecord.class, BuilderShape.class)) {
			ObjectModel<?> model = objectModel(models, type);
			Object maker = model.maker();
			for (Field field : model.fields()) {
				field.set(maker, "v-" + field.key());
			}
			Object instance = model.make(maker);
			Assert.assertNotNull(instance, "make must produce an instance for " + type);
			if (type == BuilderShape.class) {
				// Builder models register mutators only (no accessors), so
				// the built instance cannot be read back through the fields.
				continue;
			}
			// Every field reads back the value written through the maker.
			for (Field field : model.fields()) {
				Object value = field.get(instance);
				Assert.assertEquals(value, "v-" + field.key(),
						"field " + field.key() + " of " + type);
			}
		}
	}

	/**
	 * Record make() must remain compatible with the legacy Object[] maker:
	 * an Object[] array holding the component values in declaration order
	 * must still produce the record (the generated model guards for this).
	 */
	@Test
	public void testRecordMakeAcceptsLegacyObjectArray() {
		Models models = new Models();
		ObjectModel<?> model = objectModel(models, PubRecord.class);
		Object[] args = new Object[8];
		for (int i = 0; i < args.length; i++) {
			args[i] = "arg" + i;
		}
		Object instance = model.make(args);
		Assert.assertTrue(instance instanceof PubRecord, "make must produce the record");
	}
}