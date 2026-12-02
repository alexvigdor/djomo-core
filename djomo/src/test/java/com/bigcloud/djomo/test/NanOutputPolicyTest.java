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
 * distributed under the License is distributed on the "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *******************************************************************************/
package com.bigcloud.djomo.test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.testng.Assert;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.StaticType;
import com.bigcloud.djomo.api.NanOutputPolicy;

/**
 * Tests the handling of NaN and Infinite values under every {@link NanOutputPolicy} - both the
 * serialized output, and the fidelity with which that output parses back into models. When
 * parsing, a null written by {@link NanOutputPolicy#NAN_AS_NULL} is indistinguishable from a
 * dropped NaN or Infinity; only <i>primitive</i> values that cannot represent null coalesce to
 * NaN, while reference types that can represent null (Double, Float and Number) keep null
 * distinct from NaN. A <i>missing</i> field remains null, which is distinguishable from an
 * explicit null.
 *
 * @author Alex Vigdor
 *
 */
public class NanOutputPolicyTest {

	public static record Doubles(double d, Double D, float f, Float F, Number n) {}

	public static record DH(double d) {}

	public static record DbH(Double d) {}

	public static record FH(float f) {}

	public static record FbH(Float f) {}

	public static record NH(Number n) {}

	public static record NullHolder(double d, Double D, float f, Float F, Number n, String s) {}

	public static record BoxedOnly(Double D, Float F, Number n, String s) {}

	public static record NullBoxed(Double D, Float F, double d, Number n, String s) {}

	@FunctionalInterface
	interface P {
		void run() throws Exception;
	}

	// NaN, +Infinity and -Infinity, in that order
	private static final double[] DOUBLES = { Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY };
	private static final float[] FLOATS = { Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY };

	private static Json json(NanOutputPolicy policy) {
		return Json.builder().nanOutputPolicy(policy).build();
	}

	/**
	 * The unquoted token for a non-finite value
	 */
	private static String token(double value) {
		if (Double.isNaN(value)) {
			return "NaN";
		}
		return value > 0 ? "Infinity" : "-Infinity";
	}

	/**
	 * Expected serialized form of a non-finite value under a policy; null for
	 * {@link NanOutputPolicy#NAN_THROWS} which never produces output
	 */
	private static String expectedOutput(NanOutputPolicy policy, double value) {
		return switch (policy) {
			case NAN_AS_NULL -> "null";
			case NAN_AS_STRING -> "\"" + token(value) + "\"";
			case NAN_AS_TOKEN -> token(value);
			case NAN_THROWS -> null;
		};
	}

	private static String throwMessage(double value) {
		return "Cannot serialize non-finite numbers to JSON: \"" + token(value) + "\"";
	}

	private static Doubles mixedDoubles() {
		return new Doubles(Double.NaN, Double.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NaN,
				Double.NEGATIVE_INFINITY);
	}

	private static void checkDouble(double got, double expected) {
		if (Double.isNaN(expected)) {
			Assert.assertTrue(Double.isNaN(got), "Expected NaN but got " + got);
		} else {
			Assert.assertEquals(got, expected);
		}
	}

	private static void checkFloat(float got, float expected) {
		if (Float.isNaN(expected)) {
			Assert.assertTrue(Float.isNaN(got), "Expected NaN but got " + got);
		} else {
			Assert.assertEquals(got, expected);
		}
	}

	private static void checkDoubles(Doubles got, double expD, float expF, Number expN) {
		checkDouble(got.d(), expD);
		Assert.assertNotNull(got.D(), "boxed double was lost");
		checkDouble(got.D(), expD);
		checkFloat(got.f(), expF);
		Assert.assertNotNull(got.F(), "boxed float was lost");
		checkFloat(got.F(), expF);
		Assert.assertNotNull(got.n(), "number was lost");
		checkDouble(got.n().doubleValue(), expN.doubleValue());
	}

	/**
	 * The parse result of a fully-null model: primitives coalesce to NaN, while reference
	 * types that can represent null (Double, Float and Number) keep null distinct from NaN
	 */
	private static void checkDoublesCoalesced(Doubles got) {
		Assert.assertTrue(Double.isNaN(got.d()));
		Assert.assertTrue(Float.isNaN(got.f()));
		Assert.assertNull(got.D());
		Assert.assertNull(got.F());
		Assert.assertNull(got.n());
	}

	private static void checkMixed(Doubles got) {
		Assert.assertTrue(Double.isNaN(got.d()));
		Assert.assertEquals(got.D(), Double.POSITIVE_INFINITY);
		Assert.assertEquals(got.f(), Float.NEGATIVE_INFINITY);
		Assert.assertTrue(Float.isNaN(got.F()));
		Assert.assertEquals(got.n().doubleValue(), Double.NEGATIVE_INFINITY);
	}

	private static void assertThrowsNan(String context, P r, String expectedMessage) {
		try {
			r.run();
		} catch (IllegalArgumentException e) {
			if (expectedMessage != null) {
				Assert.assertEquals(e.getMessage(), expectedMessage, context);
			}
			return;
		} catch (Exception e) {
			Assert.fail(context + " threw " + e, e);
		}
		Assert.fail(context + " did not throw IllegalArgumentException");
	}

	@Test
	public void testPolicyEnum() {
		for (NanOutputPolicy policy : NanOutputPolicy.values()) {
			for (int i = 0; i < DOUBLES.length; i++) {
				String expected = expectedOutput(policy, DOUBLES[i]);
				try {
					Assert.assertEquals(policy.applyDouble(DOUBLES[i]), expected, "applyDouble under " + policy);
					Assert.assertEquals(policy.applyFloat(FLOATS[i]), expected, "applyFloat under " + policy);
				} catch (IllegalArgumentException e) {
					Assert.assertNull(expected, "apply under " + policy + " should not throw");
					Assert.assertEquals(e.getMessage(), throwMessage(DOUBLES[i]), "apply under " + policy);
				}
			}
		}
	}

	@Test
	public void testWriterStandalone() {
		for (NanOutputPolicy policy : NanOutputPolicy.values()) {
			Json json = json(policy);
			for (int i = 0; i < DOUBLES.length; i++) {
				String expected = expectedOutput(policy, DOUBLES[i]);
				try {
					Assert.assertEquals(json.toString((Double) DOUBLES[i]), expected,
							"write double under " + policy);
					Assert.assertEquals(json.toString((Float) FLOATS[i]), expected, "write float under " + policy);
				} catch (IllegalArgumentException e) {
					Assert.assertNull(expected, "write under " + policy + " should not throw");
					Assert.assertEquals(e.getMessage(), throwMessage(DOUBLES[i]), "write under " + policy);
				}
			}
		}
	}

	@Test
	public void testWriterModel() {
		for (NanOutputPolicy policy : NanOutputPolicy.values()) {
			Json json = json(policy);
			for (int i = 0; i < DOUBLES.length; i++) {
				String v = expectedOutput(policy, DOUBLES[i]);
				try {
					Assert.assertEquals(json.toString(new DH(DOUBLES[i])), "{\"d\":" + v + "}", "double field under " + policy);
					Assert.assertEquals(json.toString(new DbH(DOUBLES[i])), "{\"d\":" + v + "}",
							"boxed double field under " + policy);
					Assert.assertEquals(json.toString(new FH(FLOATS[i])), "{\"f\":" + v + "}", "float field under " + policy);
					Assert.assertEquals(json.toString(new FbH(FLOATS[i])), "{\"f\":" + v + "}",
							"boxed float field under " + policy);
					Assert.assertEquals(json.toString(new NH(DOUBLES[i])), "{\"n\":" + v + "}", "number field under " + policy);
				} catch (IllegalArgumentException e) {
					Assert.assertNull(v, "model write under " + policy + " should not throw");
				}
			}
		}
	}

	@Test
	public void testWriterThrows() {
		Json json = json(NanOutputPolicy.NAN_THROWS);
		assertThrowsNan("write DH NaN", () -> json.toString(new DH(Double.NaN)), throwMessage(Double.NaN));
		assertThrowsNan("write DH +Infinity", () -> json.toString(new DH(Double.POSITIVE_INFINITY)),
				throwMessage(Double.POSITIVE_INFINITY));
		assertThrowsNan("write DH -Infinity", () -> json.toString(new DH(Double.NEGATIVE_INFINITY)),
				throwMessage(Double.NEGATIVE_INFINITY));
		assertThrowsNan("write FH NaN", () -> json.toString(new FH(Float.NaN)), throwMessage(Float.NaN));
		assertThrowsNan("write FH +Infinity", () -> json.toString(new FH(Float.POSITIVE_INFINITY)),
				throwMessage(Float.POSITIVE_INFINITY));
		assertThrowsNan("write FH -Infinity", () -> json.toString(new FH(Float.NEGATIVE_INFINITY)),
				throwMessage(Float.NEGATIVE_INFINITY));
		// finite values are unaffected by the strict policy
		Assert.assertEquals(json.toString(new DH(1.5)), "{\"d\":1.5}");
	}

	@Test
	public void testRoundTripModel() throws IOException {
		Doubles[] cases = { new Doubles(Double.NaN, Double.NaN, Float.NaN, Float.NaN, Double.NaN),
				new Doubles(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Float.POSITIVE_INFINITY,
						Float.POSITIVE_INFINITY, Double.POSITIVE_INFINITY),
				new Doubles(Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY,
						Float.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY),
				mixedDoubles() };
		for (NanOutputPolicy policy : NanOutputPolicy.values()) {
			Json json = json(policy);
			for (int c = 0; c < cases.length; c++) {
				Doubles in = cases[c];
				if (policy == NanOutputPolicy.NAN_THROWS) {
					assertThrowsNan("write model under " + policy, () -> json.toString(in), null);
					continue;
				}
				Doubles got = json.fromString(json.toString(in), Doubles.class);
				if (policy == NanOutputPolicy.NAN_AS_NULL) {
					// null is indistinguishable from a dropped NaN or Infinity; primitives coalesce, wrappers stay null
					checkDoublesCoalesced(got);
				} else if (c == cases.length - 1) {
					// mixed case: each field keeps its own value
					checkMixed(got);
				} else {
					checkDoubles(got, in.d(), in.f(), in.n());
				}
			}
		}
	}

	@Test
	public void testRoundTripStandalone() throws IOException {
		for (NanOutputPolicy policy : NanOutputPolicy.values()) {
			if (policy == NanOutputPolicy.NAN_THROWS) {
				assertThrowsNan("write standalone under NAN_THROWS", () -> json(policy).toString((Double) Double.NaN),
						throwMessage(Double.NaN));
				continue;
			}
			Json json = json(policy);
			boolean coalesce = policy == NanOutputPolicy.NAN_AS_NULL;
			for (int i = 0; i < DOUBLES.length; i++) {
				Double d = json.fromString(json.toString((Double) DOUBLES[i]), Double.class);
				Float f = json.fromString(json.toString((Float) FLOATS[i]), Float.class);
				if (coalesce) {
					// wrappers can represent null, so they keep null distinct from NaN
					Assert.assertNull(d, "boxed double should stay null under " + policy);
					Assert.assertNull(f, "boxed float should stay null under " + policy);
				} else {
					checkDouble(d, DOUBLES[i]);
					checkFloat(f, FLOATS[i]);
				}
			}
		}
	}

	@Test
	public void testRoundTripCollections() throws IOException {
		StaticType<List<Double>> listDoubleType = new StaticType<>() {};
		StaticType<List<Float>> listFloatType = new StaticType<>() {};
		StaticType<Map<String, Double>> mapType = new StaticType<>() {};
		List<Double> doubles = List.of(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
		List<Float> floats = List.of(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY);
		Map<String, Double> map = Map.of("a", Double.NaN, "b", Double.POSITIVE_INFINITY, "c", Double.NEGATIVE_INFINITY);
		for (NanOutputPolicy policy : NanOutputPolicy.values()) {
			Json json = json(policy);
			if (policy == NanOutputPolicy.NAN_THROWS) {
				assertThrowsNan("write collection under NAN_THROWS", () -> json.toString(doubles), null);
				continue;
			}
			boolean coalesce = policy == NanOutputPolicy.NAN_AS_NULL;
			List<Double> ds = json.fromString(json.toString(doubles), listDoubleType);
			List<Float> fs = json.fromString(json.toString(floats), listFloatType);
			Map<String, Double> ms = json.fromString(json.toString(map), mapType);
			Assert.assertEquals(ds.size(), doubles.size());
			Assert.assertEquals(fs.size(), floats.size());
			Assert.assertEquals(ms.size(), map.size());
			for (int i = 0; i < doubles.size(); i++) {
				if (coalesce) {
					// boxed elements keep null distinct from NaN
					Assert.assertNull(ds.get(i), "double element should stay null under " + policy);
					Assert.assertNull(fs.get(i), "float element should stay null under " + policy);
				} else {
					checkDouble(ds.get(i), doubles.get(i));
					checkFloat(fs.get(i), floats.get(i));
				}
			}
			if (coalesce) {
				Assert.assertNull(ms.get("a"), "map value should stay null under " + policy);
				Assert.assertNull(ms.get("b"), "map value should stay null under " + policy);
				Assert.assertNull(ms.get("c"), "map value should stay null under " + policy);
			} else {
				checkDouble(ms.get("a"), Double.NaN);
				checkDouble(ms.get("b"), Double.POSITIVE_INFINITY);
				checkDouble(ms.get("c"), Double.NEGATIVE_INFINITY);
			}
		}
	}

	@Test
	public void testNullParsing() throws IOException {
		Json json = new Json();
		// null is preserved for wrapper targets that can represent null
		Assert.assertNull(json.fromString("null", Double.class));
		Assert.assertNull(json.fromString("null", Float.class));
		// Number is a reference type, so it keeps null distinct from NaN like the other wrappers
		Assert.assertNull(json.fromString("null", Number.class));
		// explicit null in every numeric field of a model
		NullHolder holder = json.fromString(
				"{\"d\":null,\"D\":null,\"f\":null,\"F\":null,\"n\":null,\"s\":null}", NullHolder.class);
		// primitives cannot represent null, so they coalesce to NaN
		Assert.assertTrue(Double.isNaN(holder.d()));
		Assert.assertTrue(Float.isNaN(holder.f()));
		// wrappers and Number can represent null, so they keep null distinct from NaN
		Assert.assertNull(holder.D());
		Assert.assertNull(holder.F());
		Assert.assertNull(holder.n());
		Assert.assertNull(holder.s());
		// a missing field is distinguishable from null, and remains null
		BoxedOnly boxed = json.fromString("{}", BoxedOnly.class);
		Assert.assertNull(boxed.D());
		Assert.assertNull(boxed.F());
		Assert.assertNull(boxed.n());
		Assert.assertNull(boxed.s());
	}

	@Test
	public void testWriteNullWrappers() {
		// null remains null under every policy; the policy only affects non-finite values
		for (NanOutputPolicy policy : NanOutputPolicy.values()) {
			Assert.assertEquals(json(policy).toString(new NullBoxed(null, null, 1.5, null, "x")),
					"{\"D\":null,\"F\":null,\"d\":1.5,\"n\":null,\"s\":\"x\"}", "write null wrappers under " + policy);
		}
	}

	@Test
	public void testStringParsing() throws IOException {
		Json json = new Json();
		// quoted non-finite values, as written by NAN_AS_STRING
		Assert.assertTrue(Double.isNaN(json.fromString("\"NaN\"", Double.class)));
		Assert.assertEquals(json.fromString("\"Infinity\"", Double.class), Double.POSITIVE_INFINITY);
		Assert.assertEquals(json.fromString("\"-Infinity\"", Double.class), Double.NEGATIVE_INFINITY);
		Assert.assertTrue(Float.isNaN(json.fromString("\"NaN\"", Float.class)));
		Assert.assertEquals(json.fromString("\"Infinity\"", Float.class), Float.POSITIVE_INFINITY);
		Assert.assertEquals(json.fromString("\"-Infinity\"", Float.class), Float.NEGATIVE_INFINITY);
		Number n = json.fromString("\"Infinity\"", Number.class);
		Assert.assertEquals(n.doubleValue(), Double.POSITIVE_INFINITY);
		// leading whitespace is tolerated
		Assert.assertTrue(Double.isNaN(json.fromString("   \t \"NaN\"", Double.class)));
		// bare tokens, as written by NAN_AS_TOKEN
		Assert.assertTrue(Double.isNaN(json.fromString("NaN", Double.class)));
		Assert.assertEquals(json.fromString("Infinity", Double.class), Double.POSITIVE_INFINITY);
		Assert.assertEquals(json.fromString("-Infinity", Double.class), Double.NEGATIVE_INFINITY);
		Assert.assertEquals(json.fromString("\"1.5\"", Double.class), 1.5);
		// other quoted strings are not numbers
		assertNumberFormat(() -> json.fromString("\"banana\"", Double.class));
		assertNumberFormat(() -> json.fromString("\"NaN2\"", Double.class));
	}

	private static void assertNumberFormat(P r) {
		try {
			r.run();
		} catch (NumberFormatException e) {
			return;
		} catch (Exception e) {
			Assert.fail("Expected NumberFormatException but got " + e, e);
		}
		Assert.fail("Expected NumberFormatException");
	}

	@Test
	public void testIndentedRoundTrip() throws IOException {
		for (NanOutputPolicy policy : NanOutputPolicy.values()) {
			Json json = json(policy);
			Doubles in = mixedDoubles();
			if (policy == NanOutputPolicy.NAN_THROWS) {
				assertThrowsNan("indented write under " + policy, () -> json.toString(in, "  "), null);
				continue;
			}
			Doubles got = json.fromString(json.toString(in, "  "), Doubles.class);
			if (policy == NanOutputPolicy.NAN_AS_NULL) {
				checkDoublesCoalesced(got);
			} else {
				checkMixed(got);
			}
		}
	}

	@Test
	public void testBinaryRoundTrip() throws IOException {
		for (NanOutputPolicy policy : NanOutputPolicy.values()) {
			Json json = json(policy);
			Doubles in = mixedDoubles();
			if (policy == NanOutputPolicy.NAN_THROWS) {
				assertThrowsNan("binary write under " + policy, () -> json.write(in, new ByteArrayOutputStream()),
						null);
				continue;
			}
			ByteArrayOutputStream bos = new ByteArrayOutputStream();
			json.write(in, bos);
			Doubles got = json.read(bos.toByteArray(), Doubles.class);
			if (policy == NanOutputPolicy.NAN_AS_NULL) {
				checkDoublesCoalesced(got);
			} else {
				checkMixed(got);
			}
		}
	}

	@Test
	public void testFiniteUnaffected() throws IOException {
		double[] finiteDoubles = { 0.0, -0.0, 1.25, -387.2498, 1e308, 5e-324, -5e-324, 1.234e-7 };
		float[] finiteFloats = { 0.0f, -0.0f, 1.25f, 3e-38f, -1.4012985e-45f, Float.MAX_VALUE, -Float.MAX_VALUE };
		Json baseline = new Json();
		for (double v : finiteDoubles) {
			for (NanOutputPolicy policy : NanOutputPolicy.values()) {
				Json json = json(policy);
				String expected = baseline.toString((Double) v);
				Assert.assertEquals(json.toString((Double) v), expected,
						"policy " + policy + " altered finite double output");
				Double got = json.fromString(expected, Double.class);
				Assert.assertEquals(Double.doubleToRawLongBits(got), Double.doubleToRawLongBits(v));
			}
		}
		for (float v : finiteFloats) {
			for (NanOutputPolicy policy : NanOutputPolicy.values()) {
				Json json = json(policy);
				String expected = baseline.toString((Float) v);
				Assert.assertEquals(json.toString((Float) v), expected,
						"policy " + policy + " altered finite float output");
				Float got = json.fromString(expected, Float.class);
				Assert.assertEquals(Float.floatToIntBits(got), Float.floatToIntBits(v));
			}
		}
		// finite values round-trip a model exactly under every policy, including the strict one
		Doubles in = new Doubles(1.25, -387.2498, 3e-38f, -0.0f, 1.5);
		for (NanOutputPolicy policy : NanOutputPolicy.values()) {
			Json json = json(policy);
			Doubles got = json.fromString(json.toString(in), Doubles.class);
			Assert.assertEquals(Double.doubleToRawLongBits(got.d()), Double.doubleToRawLongBits(1.25));
			Assert.assertEquals(Double.doubleToRawLongBits(got.D()), Double.doubleToRawLongBits(-387.2498));
			Assert.assertEquals(Float.floatToIntBits(got.f()), Float.floatToIntBits(3e-38f));
			Assert.assertEquals(Float.floatToIntBits(got.F()), Float.floatToIntBits(-0.0f));
			Assert.assertEquals(got.n().doubleValue(), 1.5);
		}
	}
}
