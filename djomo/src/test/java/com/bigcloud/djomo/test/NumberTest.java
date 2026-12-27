/*******************************************************************************
 * Copyright 2022 Alex Vigdor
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

import static org.testng.Assert.assertEquals;

import java.io.CharArrayWriter;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;

import org.testng.Assert;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.api.NanOutputPolicy;
import com.bigcloud.djomo.base.BaseParserFilter;
import com.bigcloud.djomo.internal.FloatingParser;

public class NumberTest {
	Json json = new Json();

	@Test
	public void testDoubles() throws IOException {
		Json json = Json.builder().nanOutputPolicy(NanOutputPolicy.NAN_AS_TOKEN).build();
		for (int sign = 0; sign < 2; sign++) {
			for (int exp = 0; exp < 2048; exp++) {
				for (int mantissaBits = 0; mantissaBits < 52; mantissaBits++) {
					for (int evenOdd = 0; evenOdd < 2; evenOdd++) {
						long rawval = sign;
						rawval = (rawval << 11) | exp;
						long mantissa = 0;
						for (int i = 0; i < mantissaBits; i++) {
							mantissa = (mantissa << 1) + 1;
						}
						mantissa = (mantissa << 1) + evenOdd;
						rawval = (rawval << 52) | mantissa;
						Double d = Double.longBitsToDouble(rawval);
						String ds = json.toString(d);
						Double round = Double.valueOf(ds);
						Assert.assertEquals(round, d);
						Double parsed = json.fromString(ds, Double.class);
						if (!round.equals(parsed)) {
							System.out.println("Got " + parsed + " from " + ds + " or " + d);
						}
						Assert.assertEquals(parsed, round);
					}
				}
			}
		}
	}

	@Test
	public void testFloats() throws IOException {
		Json json = Json.builder().nanOutputPolicy(NanOutputPolicy.NAN_AS_TOKEN).build();
		for (int sign = 0; sign < 2; sign++) {
			for (int exp = 0; exp < 256; exp++) {
				for (int mantissaBits = 0; mantissaBits < 23; mantissaBits++) {
					for (int evenOdd = 0; evenOdd < 2; evenOdd++) {
						int rawval = sign;
						rawval = (rawval << 8) | exp;
						int mantissa = 0;
						for (int i = 0; i < mantissaBits - 1; i++) {
							mantissa = (mantissa << 1) + 1;
						}
						mantissa = (mantissa << 1) + evenOdd;
						rawval = (rawval << 23) | mantissa;
						Float f = Float.intBitsToFloat(rawval);
						String ds = json.toString(f);
						Float round = Float.valueOf(ds);
						Assert.assertEquals(round, f);
						Float parsed = json.fromString(ds, Float.class);
						Assert.assertEquals(parsed, f);
					}
				}
			}
		}
	}

	@Test
	public void testMaxMin() throws IOException {
		for (Long testCase : new Long[] { Long.MAX_VALUE, Long.MAX_VALUE - 1, Long.MIN_VALUE, Long.MIN_VALUE + 1 }) {
			Long parsed = json.fromString(testCase.toString(), Long.class);
			Assert.assertEquals(parsed, testCase);
		}
	}

	@Test
	public void testDeepLoops() throws IOException {
		char[] sample = new char[100];
		Arrays.fill(sample, ' ');
		sample[90] = '1';
		sample[91] = '2';
		String sampleString = new String(sample);
		int ival = json.fromString(sampleString, Integer.class);
		Assert.assertEquals(ival, 12);
		long lval = json.fromString(sampleString, Long.class);
		Assert.assertEquals(lval, 12);
		double dval = json.fromString(sampleString, Double.class);
		Assert.assertEquals(dval, 12);
		sample[89] = '-';
		sampleString = new String(sample);
		ival = json.fromString(sampleString, Integer.class);
		Assert.assertEquals(ival, -12);
		lval = json.fromString(sampleString, Long.class);
		Assert.assertEquals(lval, -12);
		dval = json.fromString(sampleString, Double.class);
		Assert.assertEquals(dval, -12);
	}

	@Test
	public void testOverflowParse() {
		String sample = "9007199254740993";
		Number n = json.fromString(sample, Number.class);
		Assert.assertEquals(n, 9007199254740993l);
	}

	@DataProvider(name = "toughNumbers")
	public Number[] provideToughNumbers() {
		char[] bigInt = new char[16000];
		Arrays.fill(bigInt, '1');
		String bigString = new String(bigInt);

		return new Number[] {
				9007199254740993l,
				-9007199254740993l,
				new BigDecimal("1e1000"),
				new BigDecimal("1e-1000"),
				new BigInteger(bigString),
				new BigDecimal(bigString.concat(".1"))
		};
	}

	public record NumberHolder(Number number) {
	};

	@Test(dataProvider = "toughNumbers")
	public void testOverflow(Number n) {
		NumberHolder nh = new NumberHolder(n);
		String ser = json.toString(nh);
		NumberHolder rt = json.fromString(ser, NumberHolder.class);
		Assert.assertEquals(rt, nh);
	}

	@Test(dataProvider = "toughNumbers")
	public void testOverflowString(Number n) {
		NumberHolder nh = new NumberHolder(n);
		String ser = json.toString(nh);
		StringSeqFilter filter = new StringSeqFilter();
		NumberHolder rt = json.fromString(ser, NumberHolder.class, filter);
		Assert.assertEquals(rt, nh);
	}

	@Test
	public void testIntegerBoundaries() {
		// values within int range are represented as Integer
		Assert.assertEquals(json.fromString("2147483647", Number.class), Integer.valueOf(Integer.MAX_VALUE));
		Assert.assertEquals(json.fromString("-2147483648", Number.class), Integer.valueOf(Integer.MIN_VALUE));
		Assert.assertEquals(json.fromString("-2147483649", Number.class), Long.valueOf(-2147483649l));
		// values beyond int range are represented as Long, exactly
		Assert.assertEquals(json.fromString("2147483648", Number.class), Long.valueOf(2147483648l));
		Assert.assertEquals(json.fromString("9223372036854775807", Number.class), Long.valueOf(Long.MAX_VALUE));
		Assert.assertEquals(json.fromString("-9223372036854775808", Number.class), Long.valueOf(Long.MIN_VALUE));
		// values beyond long range overflow into BigInteger, exactly
		Assert.assertEquals(json.fromString("9223372036854775808", Number.class),
				new BigInteger("9223372036854775808"));
		Assert.assertEquals(json.fromString("-9223372036854775809", Number.class),
				new BigInteger("-9223372036854775809"));
		// negative zero collapses to zero
		Assert.assertEquals(json.fromString("-0", Number.class), Integer.valueOf(0));
	}

	@Test
	public void testBigIntegerOverflow() {
		String sample = "1" + "0".repeat(30);
		Number n = json.fromString(sample, Number.class);
		Assert.assertEquals(n, new BigInteger(sample));
		// a long with many leading zeros is still parsed by value
		String padded = "0".repeat(80) + "9007199254740993";
		Assert.assertEquals(json.fromString(padded, Number.class), Long.valueOf(9007199254740993l));
	}

	@Test
	public void testBigDecimalPrecision() {
		String digits = "9".repeat(50);
		String sample = digits + "." + digits;
		Number n = json.fromString(sample, Number.class);
		Assert.assertEquals(n, new BigDecimal(sample));
		// short floating point tokens remain doubles
		Assert.assertEquals(json.fromString("1.234e-0", Number.class), Double.valueOf(1.234));
	}

	@Test
	public void testFloatingParserExactLengthBuffers() {
		// FloatingParser must not read beyond the end of the token: tokens that
		// end exactly at the end of the backing array must parse (or fail
		// cleanly), never throw ArrayIndexOutOfBoundsException
		char[] exp = "1e5".toCharArray();
		Assert.assertEquals(FloatingParser.parseNumber(exp, 0, exp.length), 1e5);
		char[] negExp = "-1.5e-3".toCharArray();
		Assert.assertEquals(FloatingParser.parseNumber(negExp, 0, negExp.length), -1.5e-3);
		char[] zero = "0".toCharArray();
		Assert.assertEquals(FloatingParser.parseNumber(zero, 0, zero.length), 0.0);
		for (String malformed : new String[] { "-", "1e", "1e-", "1e+" }) {
			char[] buf = malformed.toCharArray();
			try {
				FloatingParser.parseNumber(buf, 0, buf.length);
				Assert.fail("expected NumberFormatException for " + malformed);
			} catch (NumberFormatException expected) {
			}
		}
	}

	@Test
	public void testFloatingParserCorrectRounding() {
		// the double path must produce the nearest representable double, matching
		// exact BigDecimal conversion
		String[] tokens = {
				"1.00000000000000000000000000000000000000000000001",
				"0.1", "0.2", "0.3",
				"9007199254740993",
				"1.7976931348623157e308",
				"2.2250738585072011e-308",
				"4.9e-324",
				"1e-320",
				"1e309",
				"7.2057594037927933e+16" };
		for (String tok : tokens) {
			char[] buf = tok.toCharArray();
			Assert.assertEquals(FloatingParser.parseNumber(buf, 0, buf.length),
					new BigDecimal(tok).doubleValue(), tok);
		}
	}

	@Test
	public void testFloatingPathParity() {
		// the char[] fast path and the generic CharSequence path must produce
		// identical results (and identical failures) for the same tokens
		StringSeqFilter filter = new StringSeqFilter();
		String[] tokens = {
				"1.5", "-0.0", "0.0", "0.1", "1.234e-0", "4.9e-324",
				"1e-400", "1e400", "1e309", "-1e-1000",
				"005060939071436", "+1.5", "1e", "-" };
		for (String tok : tokens) {
			Object direct;
			Object filtered;
			try {
				direct = json.fromString(tok, Number.class);
			} catch (Exception e) {
				direct = e.getClass();
			}
			try {
				filtered = json.fromString(tok, Number.class, filter);
			} catch (Exception e) {
				filtered = e.getClass();
			}
			Assert.assertEquals(filtered, direct, tok);
		}
	}

	@Test
	public void testIntegerStream() {
		int[] ints = { -1, 1, -12, 12, -123, 123, -1234, 1234, -12345, 124345, -123456, 123456, -12345657, 1234567,
				-12345678, 12345678, -123456789, 123456789, -1234567890, 1234567890, -214_748_363, 214_748_363,
				214_748_3639, -214_748_3639, -214_748_3643, 214_748_3643, Integer.MAX_VALUE };
		CharArrayWriter sw = new CharArrayWriter();
		try(var jsonWriter = json.newJsonWriter(sw)) {
			for (var i : ints) {
				jsonWriter.visitInt(i);
				jsonWriter.nextValue();
			}
		}
		try (var stream = json.readStream(new StringReader(sw.toString()), int.class)) {
			assertEquals(stream.toArray(), Arrays.stream(ints).boxed().toArray());
		}
		try (var stream = json.readStream(new DripReader(new StringReader(sw.toString()), 1), int.class)) {
			assertEquals(stream.toArray(), Arrays.stream(ints).boxed().toArray());
		}
	}

	@Test
	public void testLongStream() {
		long[] longs = { -1, 1, -12, 12, -123, 123, -1234, 1234, -12345, 124345, -123456, 123456, -12345657, 1234567,
				-12345678, 12345678, -123456789, 123456789, -1234567890, 1234567890,
				-12345678901l, 12345678901l, -123456789012l, 123456789012l, -1234567890123l, 1234567890123l,
				-12345678901234l, 12345678901234l, -123456789012345l, 123456789012345l,
				-1234567890123456l, 1234567890123456l, -12345678901234567l, 12345678901234567l,
				-123456789012345678l, 123456789012345678l, -1234567890123456789l, 1234567890123456789l,
				-1234567890123456789l, 1234567890123456789l, -922_337_203_685_477_5799l, 922_337_203_685_477_5799l,
				-922_337_203_685_477_5801l, 922_337_203_685_477_5801l,
				Long.MAX_VALUE };
		CharArrayWriter sw = new CharArrayWriter();
		try(var jsonWriter = json.newJsonWriter(sw)) {
			for (var i : longs) {
				jsonWriter.visitLong(i);
				jsonWriter.nextValue();
			}
		}
		try (var stream = json.readStream(new StringReader(sw.toString()), long.class)) {
			assertEquals(stream.toArray(), Arrays.stream(longs).boxed().toArray());
		}
		try (var stream = json.readStream(new DripReader(new StringReader(sw.toString()), 1), long.class)) {
			assertEquals(stream.toArray(), Arrays.stream(longs).boxed().toArray());
		}
	}

	@Test
	public void testGenericCharSequence() throws IOException {
		// exercise the non-CharArraySequence path by coercing parsed tokens to String
		StringSeqFilter filter = new StringSeqFilter();
		Assert.assertEquals(json.fromString("9007199254740993", Number.class, filter), Long.valueOf(9007199254740993l));
		Assert.assertEquals(json.fromString("-2147483649", Number.class, filter), Long.valueOf(-2147483649l));
		Assert.assertEquals(json.fromString("9223372036854775808", Number.class, filter),
				new BigInteger("9223372036854775808"));
		String digits = "9".repeat(50);
		String sample = digits + "." + digits;
		Assert.assertEquals(json.fromString(sample, Number.class, filter), new BigDecimal(sample));
		Assert.assertEquals(json.fromString("1.234e-0", Number.class, filter), Double.valueOf(1.234));
	}

	/**
	 * A parser filter that replaces token CharSequences with plain Strings so that
	 * NumberModel takes its generic CharSequence path instead of the char[] fast
	 * path.
	 */
	private static class StringSeqFilter extends BaseParserFilter {
		@Override
		public CharSequence parseString() {
			CharSequence cs = super.parseString();
			return cs == null ? null : cs.toString();
		}
	}
}
