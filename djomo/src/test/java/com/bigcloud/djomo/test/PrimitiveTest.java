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
import java.io.StringReader;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.testng.Assert;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.Models;
import com.bigcloud.djomo.StaticType;
import com.bigcloud.djomo.api.Model;
import com.bigcloud.djomo.error.ModelException;

import lombok.Builder;
import lombok.Value;

public class PrimitiveTest {
	Json Json = new Json();
	@Test
	public void testPrimitives() throws IOException {
		Primitives ps = Primitives.builder()
				.by(Byte.MAX_VALUE)
				.sh(Short.MIN_VALUE)
				.in(Integer.MAX_VALUE)
				.lo(Long.MAX_VALUE)
				.fl(3e-38f)
				.du(1e308)
				.bo(Boolean.TRUE)
				.ch('C')
				.build();
		String json = Json.toString(ps);
		Primitives rt = Json.fromString(json, Primitives.class);
		Assert.assertEquals(rt, ps);
	}

	@Test
	public void testPrimitiveBoundaries() throws IOException {
		Primitives ps = Primitives.builder()
				.by(Byte.MAX_VALUE)
				.sh(Short.MIN_VALUE)
				.in(Integer.MAX_VALUE)
				.lo(Long.MAX_VALUE)
				.fl(3e-38f)
				.du(1e308)
				.bo(Boolean.TRUE)
				.ch('C')
				.build();
		String json = Json.toString(ps);
		for(int i = 0; i < 24; i++) {
			try(DripReader reader = new DripReader(new StringReader(json), i)){
				Primitives rt = Json.read(reader, Primitives.class);
				Assert.assertEquals(rt, ps);
			}
		}
	}

	@Test
	public void testPrimitiveWrappers() throws IOException {
		PrimitiveWrappers ps = PrimitiveWrappers.builder()
				.by(Byte.MAX_VALUE)
				.sh(Short.MAX_VALUE)
				.in(Integer.MAX_VALUE)
				.lo(Long.MAX_VALUE)
				.fl(3e38f)
				.du(1e+308)
				.bo(Boolean.TRUE)
				.ch('C')
				.uuid(UUID.randomUUID())
				.build();
		String json = Json.toString(ps);
		PrimitiveWrappers rt = Json.fromString(json, PrimitiveWrappers.class);
		Assert.assertEquals(rt, ps);
	}

	@Test
	public void testPrimitiveWrapperBoundaries() throws IOException {
		PrimitiveWrappers ps = PrimitiveWrappers.builder()
				.by(Byte.MAX_VALUE)
				.sh(Short.MAX_VALUE)
				.in(Integer.MAX_VALUE)
				.lo(Long.MAX_VALUE)
				.fl(3e38f)
				.du(1e+308)
				.bo(Boolean.TRUE)
				.ch('C')
				.uuid(UUID.randomUUID())
				.build();
		String json = Json.toString(ps);
		for(int i = 0; i < 24; i++) {
			try(DripReader reader = new DripReader(new StringReader(json), i)){
				PrimitiveWrappers rt = Json.read(reader, PrimitiveWrappers.class);
				Assert.assertEquals(rt, ps);
			}
		}
	}

	@Test
	public void testNegativePrimitiveWrappers() throws IOException {
		PrimitiveWrappers ps = PrimitiveWrappers.builder()
				.by(Byte.MIN_VALUE)
				.sh(Short.MIN_VALUE)
				.in(Integer.MIN_VALUE)
				.lo(Long.MIN_VALUE)
				.fl(-Float.MAX_VALUE)
				.du(-Double.MAX_VALUE)
				.bo(Boolean.FALSE)
				.ch('C')
				.build();
		String json = Json.toString(ps);
		PrimitiveWrappers rt = Json.fromString(json, PrimitiveWrappers.class);
		Assert.assertEquals(rt, ps);
	}

	@Test
	public void testNullPrimitiveWrappers() throws IOException {
		PrimitiveWrappers ps = PrimitiveWrappers.builder().build();
		String json = Json.toString(ps);
		PrimitiveWrappers rt = Json.fromString(json, PrimitiveWrappers.class);
		Assert.assertEquals(rt, ps);
	}

	@Test
	public void testNumberBuffer() throws IOException {
		Models models = new Models();
		Map<String, Number> samples = Map.of("-387.2498e+13", -387.2498e+13, "-387.2498e+0", -387.2498, "-387.2", -387.2, "-387.", -387.0, "-3", -3.0);
		char[] prefix = new char[8190];
		Arrays.fill(prefix, ' ');
		String prefixStr = new String(prefix);
		Json json = new Json();
		samples.forEach((str, num) -> {
			Double val = json.fromString(prefixStr+str, Double.class);
			Assert.assertEquals(val, num);
		});
		var listDoubleType = new StaticType<List<Double>>() {};
		samples.forEach((str, num) -> {
			List<Double> val = (List<Double>) json.fromString("["+prefixStr+str+"]", listDoubleType);
			Assert.assertEquals(val.get(0), num);
		});
	}

	@Test(expectedExceptions = NumberFormatException.class)
	public void testBadNumber() throws IOException {
		Json json = new Json();
		json.fromString("-1..0", Double.class);
	}

	@Test(expectedExceptions = ModelException.class)
	public void testEmptyNumber() throws IOException {
		Json json = new Json();
		json.fromString("", Double.class);
	}

	@Test(expectedExceptions = NumberFormatException.class)
	public void testBadDoubleString() throws IOException {
		new Json().fromString("-1..0", double.class);
	}

	@Test(expectedExceptions = NumberFormatException.class)
	public void testBadNumberString() throws IOException {
		new Json().fromString("-1..0", Number.class);
	}

	@Test
	public void testNumberString() throws IOException {
		Object val = new Json().fromString("1.234e-0", Number.class);
		Assert.assertEquals(val, 1.234);
	}

	@Test
	public void testPrimitiveStreams() {
		Models models = new Models();
		Model<Stream> streamModel = models.get(Stream.class);
		double[] ddata = { 1.0, 2.0, 3.0 };
		double dsum = (double) streamModel.convert(ddata).collect(Collectors.summingDouble(d -> (double) d));
		Assert.assertEquals(dsum, 6);
		long[] ldata = { 4, 5, 6 };
		long lsum = (long) streamModel.convert(ldata).collect(Collectors.summingLong(d -> (long) d));
		Assert.assertEquals(lsum, 15);
		int[] idata = { 7, 8, 9 };
		int isum = (int) streamModel.convert(idata).collect(Collectors.summingInt(d -> (int) d));
		Assert.assertEquals(isum, 24);
	}

	@Test
	public void testPrimitiveArrays() throws IOException {
		Json json = new Json();
		long[] ldata = { 4, 5, 6 };
		String jsonStr = json.toString(ldata);
		long[] ldata2 = json.fromString(jsonStr, long[].class);
		Assert.assertEquals(ldata, ldata2);
		long[] ldata3 = json.fromString(jsonStr, ldata);
		Assert.assertEquals(ldata3, LongStream.concat(Arrays.stream(ldata), Arrays.stream(ldata)).toArray());
		int[] idata = { 7, 8, 9 };
		jsonStr = json.toString(idata);
		int[] idata2 = json.fromString(jsonStr, int[].class);
		Assert.assertEquals(idata, idata2);
		int[] idata3 = json.fromString(jsonStr, idata);
		Assert.assertEquals(idata3, IntStream.concat(Arrays.stream(idata), Arrays.stream(idata)).toArray());
		double[] ddata = { 1.0, 2.0, 3.1 };
		jsonStr = json.toString(ddata);
		double[] ddata2 = json.fromString(jsonStr, double[].class);
		Assert.assertEquals(ddata, ddata2);
		double[] ddata3 = json.fromString(jsonStr, ddata);
		Assert.assertEquals(ddata3, DoubleStream.concat(Arrays.stream(ddata), Arrays.stream(ddata)).toArray());
	}

	@Builder
	@Value
	public static class Primitives {
		byte by;
		short sh;
		int in;
		long lo;
		float fl;
		double du;
		boolean bo;
		char ch;
	}

	@Builder
	@Value
	public static class PrimitiveWrappers {
		Byte by;
		Short sh;
		Integer in;
		Long lo;
		Float fl;
		Double du;
		Boolean bo;
		Character ch;
		UUID uuid;
	}
}
