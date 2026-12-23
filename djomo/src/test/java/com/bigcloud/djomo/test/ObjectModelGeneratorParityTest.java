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
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

import org.testng.Assert;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.Models;
import com.bigcloud.djomo.annotation.Property;
import com.bigcloud.djomo.api.Field;
import com.bigcloud.djomo.api.ObjectModel;
import com.bigcloud.djomo.filter.visitors.OmitNullFieldVisitor;
import com.bigcloud.djomo.filter.visitors.RenameVisitor;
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

	public enum Color {
		RED,
		GREEN,
		BLUE
	}

	/**
	 * A bean shape covering every value category the generated visitFields
	 * collapses: all numeric primitives and wrappers, char, string, null
	 * string, UUID, BigInteger, BigDecimal, temporals, enums, a nested object,
	 * a list (with a null item) and a map.
	 */
	public static class RichBean {
		public int i;
		public Integer iBox;
		public long l;
		public double d;
		public float f;
		public boolean b;
		public byte by;
		public short s;
		public char c;
		public String str;
		public String nullStr;
		public UUID uuid;
		public BigInteger bi;
		public BigDecimal bd;
		public Instant instant;
		public LocalDateTime ldt;
		public LocalDate ld;
		public Color color;
		public RichBean nested;
		public List<String> list;
		public Map<String, String> map;
	}

	/** A record shape with the same rich layout (minus the nullables). */
	public record RichRecord(int i, Integer iBox, long l, double d, float f, boolean b, byte by, short s,
			char c, String str, UUID uuid, BigInteger bi, BigDecimal bd, Instant instant,
			LocalDateTime ldt, LocalDate ld, Color color, RichBean nested) {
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
				.factory(RichBean.class, factory)
				.factory(RichRecord.class, factory)
				.build();
	}

	private static RichBean richBean() {
		RichBean bean = new RichBean();
		bean.i = 1;
		bean.iBox = null;
		bean.l = 2L;
		bean.d = 3.5d;
		bean.f = 1.25f;
		bean.b = true;
		bean.by = (byte) 7;
		bean.s = (short) 9;
		bean.c = 'x';
		bean.str = "str-value";
		bean.nullStr = null;
		bean.uuid = UUID.fromString("2b6b6c02-1d0e-4f5a-8c7d-9e0f1a2b3c4d");
		bean.bi = new BigInteger("123456789012345678901234567890");
		bean.bd = new BigDecimal("3.1400");
		bean.instant = Instant.parse("2026-12-22T10:15:30Z");
		bean.ldt = LocalDateTime.of(2026, 12, 22, 10, 15, 30);
		bean.ld = LocalDate.of(2026, 12, 22);
		bean.color = Color.GREEN;
		RichBean nested = new RichBean();
		nested.i = 42;
		nested.str = "nested";
		bean.nested = nested;
		bean.list = Arrays.asList("one", null, "three");
		Map<String, String> map = new LinkedHashMap<>();
		map.put("mk1", "mv1");
		map.put("mk2", "mv2");
		bean.map = map;
		return bean;
	}

	private static RichRecord richRecord() {
		RichBean bean = richBean();
		return new RichRecord(bean.i, bean.iBox, bean.l, bean.d, bean.f, bean.b, bean.by, bean.s, bean.c,
				bean.str, bean.uuid, bean.bi, bean.bd, bean.instant, bean.ldt, bean.ld, bean.color, bean.nested);
	}

	// Expected write outputs. Each JSON text below was captured from
	// byte-identical runs under both the literal model path (surefire,
	// target/classes) and the generated model path (failsafe, MRJAR).
	// Note the nested char field serializes to the literal text \u0000.
	private static final String EXPECTED_RICH_BEAN =
		"{\"b\":true,\"bd\":3.1400,\"bi\":123456789012345678901234567890,\"by\":7,\"c\":\"x\",\"color\":\"GREEN\",\"d\":3.5,\"f\":1.25,\"i\":1,\"iBox\":null,\"instant\":\"2026-12-22T10:15:30Z\",\"l\":2,\"ld\":\"2026-12-22\",\"ldt\":\"2026-12-22T10:15:30\",\"list\":[\"one\",null,\"three\"],\"map\":{\"mk1\":\"mv1\",\"mk2\":\"mv2\"},\"nested\":{\"b\":false,\"bd\":null,\"bi\":null,\"by\":0,\"c\":\"\\u0000\",\"color\":null,\"d\":0.0,\"f\":0.0,\"i\":42,\"iBox\":null,\"instant\":null,\"l\":0,\"ld\":null,\"ldt\":null,\"list\":null,\"map\":null,\"nested\":null,\"nullStr\":null,\"s\":0,\"str\":\"nested\",\"uuid\":null},\"nullStr\":null,\"s\":9,\"str\":\"str-value\",\"uuid\":\"2b6b6c02-1d0e-4f5a-8c7d-9e0f1a2b3c4d\"}";
	private static final String EXPECTED_RICH_RECORD =
		"{\"b\":true,\"bd\":3.1400,\"bi\":123456789012345678901234567890,\"by\":7,\"c\":\"x\",\"color\":\"GREEN\",\"d\":3.5,\"f\":1.25,\"i\":1,\"iBox\":null,\"instant\":\"2026-12-22T10:15:30Z\",\"l\":2,\"ld\":\"2026-12-22\",\"ldt\":\"2026-12-22T10:15:30\",\"nested\":{\"b\":false,\"bd\":null,\"bi\":null,\"by\":0,\"c\":\"\\u0000\",\"color\":null,\"d\":0.0,\"f\":0.0,\"i\":42,\"iBox\":null,\"instant\":null,\"l\":0,\"ld\":null,\"ldt\":null,\"list\":null,\"map\":null,\"nested\":null,\"nullStr\":null,\"s\":0,\"str\":\"nested\",\"uuid\":null},\"s\":9,\"str\":\"str-value\",\"uuid\":\"2b6b6c02-1d0e-4f5a-8c7d-9e0f1a2b3c4d\"}";
	private static final String EXPECTED_PUB_BEAN =
		"{\"a\":\"1\",\"ab\":null,\"abcde\":null,\"abd\":null,\"ac\":null,\"renamed\":\"8\",\"xy\":null,\"yz\":null}";
	private static final String EXPECTED_PUB_RECORD =
		"{\"a\":\"1\",\"ab\":\"2\",\"abcde\":\"7\",\"abd\":\"6\",\"ac\":\"3\",\"renamed\":\"8\",\"xy\":\"4\",\"yz\":\"5\"}";
	private static final String EXPECTED_RICH_BEAN_RENAMED =
		"{\"b\":true,\"bd\":3.1400,\"bi\":123456789012345678901234567890,\"by\":7,\"c\":\"x\",\"color\":\"GREEN\",\"d\":3.5,\"f\":1.25,\"i\":1,\"iBox\":null,\"instant\":\"2026-12-22T10:15:30Z\",\"l\":2,\"ld\":\"2026-12-22\",\"ldt\":\"2026-12-22T10:15:30\",\"list\":[\"one\",null,\"three\"],\"map\":{\"mk1\":\"mv1\",\"mk2\":\"mv2\"},\"nested\":{\"b\":false,\"bd\":null,\"bi\":null,\"by\":0,\"c\":\"\\u0000\",\"color\":null,\"d\":0.0,\"f\":0.0,\"i\":42,\"iBox\":null,\"instant\":null,\"l\":0,\"ld\":null,\"ldt\":null,\"list\":null,\"map\":null,\"nested\":null,\"nullStr\":null,\"s\":0,\"renamedStr\":\"nested\",\"uuid\":null},\"nullStr\":null,\"s\":9,\"renamedStr\":\"str-value\",\"uuid\":\"2b6b6c02-1d0e-4f5a-8c7d-9e0f1a2b3c4d\"}";
	private static final String EXPECTED_RICH_BEAN_OMIT =
		"{\"b\":true,\"bd\":3.1400,\"bi\":123456789012345678901234567890,\"by\":7,\"c\":\"x\",\"color\":\"GREEN\",\"d\":3.5,\"f\":1.25,\"i\":1,\"instant\":\"2026-12-22T10:15:30Z\",\"l\":2,\"ld\":\"2026-12-22\",\"ldt\":\"2026-12-22T10:15:30\",\"list\":[\"one\",null,\"three\"],\"map\":{\"mk1\":\"mv1\",\"mk2\":\"mv2\"},\"nested\":{\"b\":false,\"by\":0,\"c\":\"\\u0000\",\"d\":0.0,\"f\":0.0,\"i\":42,\"l\":0,\"s\":0,\"str\":\"nested\"},\"s\":9,\"str\":\"str-value\",\"uuid\":\"2b6b6c02-1d0e-4f5a-8c7d-9e0f1a2b3c4d\"}";

	/**
	 * Write parity: generated and literal models must produce byte-identical
	 * JSON for every shape. The generated model's visitFields collapses the
	 * Field indirection into an ordered series of visitor calls; it must be
	 * observationally identical to the literal fields().forEach(f -> f.visit(..))
	 * path, including the empty output for the write-only builder shape.
	 */
	@Test
	public void testWriteOutputParity() {
		for (Models models : List.of(new Models(), literalModels())) {
			Json json = new Json(models);
			Assert.assertEquals(json.toString(richBean()), EXPECTED_RICH_BEAN);
			Assert.assertEquals(json.toString(richRecord()), EXPECTED_RICH_RECORD);
			PubBean pubBean = new PubBean();
			pubBean.a = "1";
			pubBean.prop = "8";
			Assert.assertEquals(json.toString(pubBean), EXPECTED_PUB_BEAN);
			Assert.assertEquals(json.toString(new PubRecord("1", "2", "3", "4", "5", "6", "7", "8")),
					EXPECTED_PUB_RECORD);
			// Builder models register write-only fields: their visit emits
			// nothing, so the whole object serializes as {}.
			Assert.assertEquals(json.toString(BuilderShape.builder().setA("1").setProp("8").build()), "{}");
		}
	}

	/**
	 * Filtered-write parity: field-based filters must behave identically over
	 * the literal and generated models. RenameVisitor and OmitNullFieldVisitor
	 * operate on a derivative model built from the filtered field list, which
	 * calls each Field.visit individually — the generated visitFields must not
	 * interfere with it.
	 */
	@Test
	public void testFilteredWriteParity() {
		for (Models models : List.of(new Models(), literalModels())) {
			Json json = new Json(models);
			Assert.assertEquals(
					json.toString(richBean(), new RenameVisitor(RichBean.class, "str", "renamedStr")),
					EXPECTED_RICH_BEAN_RENAMED);
			Assert.assertEquals(
					json.toString(richBean(), new OmitNullFieldVisitor(RichBean.class)),
					EXPECTED_RICH_BEAN_OMIT);
		}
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
		for (Class<?> type : List.of(PubBean.class, PubRecord.class, BuilderShape.class, RichBean.class,
				RichRecord.class)) {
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