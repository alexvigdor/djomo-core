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

import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Base64;
import java.util.List;

import org.testng.Assert;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.Models;
import com.bigcloud.djomo.StaticType;
import com.bigcloud.djomo.api.Filters;
import com.bigcloud.djomo.simple.ByteArrayBasedModel;

public class BigTest {
	
	@Test
	public void testNormalBig() throws IOException{
		Big big = new Big(new BigInteger("12345678901234567890"),
				new BigDecimal("1234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890.0"));
		Json json = new Json();
		String str = json.toString(big);
		Big rt = json.fromString(str, Big.class);
		Assert.assertEquals(rt, big);
	}
	
	@Test
	public void testBinaryBig() throws IOException{
		Big big = new Big(new BigInteger("12345678901234567890"),
				new BigDecimal("1234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890.0"));
		Json json = new Json(Models.builder().factory((type, context)->{
			var lookup = MethodHandles.lookup();
			try {
				if(type == BigInteger.class) {
					return new ByteArrayBasedModel<>(type, context, lookup.findConstructor(BigInteger.class, MethodType.methodType(void.class, byte[].class)), lookup.unreflect(BigInteger.class.getMethod("toByteArray")));
				}
			}
			catch(NoSuchMethodException | IllegalAccessException e) {
				throw new RuntimeException(e);
			}
			return null;
		}).build());
		String str = json.toString(big);
		Big rt = json.fromString(str, Big.class);
		Assert.assertEquals(rt, big);
		byte[] bytes = rt.bi.toByteArray();
		BigInteger cv = json.models().get(BigInteger.class).convert(Base64.getEncoder().encodeToString(bytes));
		Assert.assertEquals(cv, rt.bi);
	}
	
	@Test
	public void testUnquotedBig() throws IOException {
		String source = "{\"bd\":123456789123456789.0123456789123456789, \"bi\": 123456789123456789123456789123456789}";
		Json json = new Json();
		var parsed = json.fromString(source);
		var big = json.fromString(source, Big.class);
		StringBuilder overflowBuilder = new StringBuilder("[");
		for(int i = 0; i < 250; i++) {
			if(i > 0) {
				overflowBuilder.append(",");
			}
			overflowBuilder.append("123456789123456789.0123456789123456789");
		}
		overflowBuilder.append("]");
		List<BigDecimal> result = json.fromString(overflowBuilder.toString(), new StaticType<List<BigDecimal>>() {});
		result.forEach(bd -> Assert.assertEquals(bd, big.bd));
	}
 	
	@Test
	public void testBareTokenOutput() throws IOException {
		Big big = new Big(new BigInteger("12345678901234567890"), new BigDecimal("123.456"));
		Json json = new Json();
		String str = json.toString(big);
		// BigInteger and BigDecimal fields are written as bare numeric tokens
		Assert.assertTrue(str.contains("\"bi\":12345678901234567890"), str);
		Assert.assertTrue(str.contains("\"bd\":123.456"), str);
		Assert.assertEquals(json.fromString(str, Big.class), big);
	}

	@Test
	public void testQuotedInput() throws IOException {
		String source = "{\"bi\":\"12345678901234567890\", \"bd\":\"123.456\"}";
		Json json = new Json();
		Big big = json.fromString(source, Big.class);
		Assert.assertEquals(big.bi(), new BigInteger("12345678901234567890"));
		Assert.assertEquals(big.bd(), new BigDecimal("123.456"));
	}

	@Test
	public void testHugeBareBigInteger() throws IOException {
		// a bare token that spans multiple IO buffers is still parsed at full precision
		String digits = "1".repeat(20000);
		String source = "{\"bi\":" + digits + ",\"bd\":" + digits + "." + digits + "}";
		Json json = new Json();
		Big big = json.fromString(source, Big.class);
		Assert.assertEquals(big.bi(), new BigInteger(digits));
		Assert.assertEquals(big.bd(), new BigDecimal(digits + "." + digits));
	}

	@Test
	public void testBigIntegerVisitorFilters() throws IOException {
		Big big = new Big(new BigInteger("12345678901234567890"), new BigDecimal("123.456"));
		Json json = new Json();
		// a filter pair that regains the quoted representation for both types
		String str = json.toString(big,
				Filters.visitBigInteger((value, visitor) -> visitor.visitString(value.toString())),
				Filters.visitBigDecimal((value, visitor) -> visitor.visitString(value.toString())));
		Assert.assertTrue(str.contains("\"bi\":\"12345678901234567890\""), str);
		Assert.assertTrue(str.contains("\"bd\":\"123.456\""), str);
		// the quoted representation still parses back
		Assert.assertEquals(json.fromString(str, Big.class), big);
	}

	@Test
	public void testBigIntegerParserFilters() throws IOException {
		// parser filters targeting the dedicated lanes
		Json json = new Json();
		String source = "{\"bi\":123,\"bd\":1.5}";
		Big big = json.fromString(source, Big.class,
				Filters.parseBigInteger(parser -> parser.parseBigInteger().multiply(BigInteger.TWO)),
				Filters.parseBigDecimal(parser -> parser.parseBigDecimal().movePointRight(1)));
		Assert.assertEquals(big.bi(), new BigInteger("246"));
		Assert.assertEquals(big.bd(), new BigDecimal("15"));
	}

	public static record Big(
			BigInteger bi,
			BigDecimal bd
			) {}
}
