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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.CharArrayWriter;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.testng.Assert;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.Models;
import com.bigcloud.djomo.StaticType;
import com.bigcloud.djomo.api.ListModel;
import com.bigcloud.djomo.api.Model;
import com.bigcloud.djomo.api.config.JsonConfig;
import com.bigcloud.djomo.base.InstanceParser;
import com.bigcloud.djomo.internal.CharBufferPool;
import com.bigcloud.djomo.io.Utf8StreamReader;
import com.bigcloud.djomo.io.Utf8StreamSink;
import com.bigcloud.djomo.json.JsonParser;
import com.bigcloud.djomo.json.JsonWriter;

public class StreamTest {
	Models Models = new Models();
	Json Json = new Json(Models);
	@Test
	public void testStream() throws IOException {
		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		String value="0XaQǨ#@ʩ$-ω[ҹ+ש!᪘≉=⪷⽙~㹚哸'𐃢🇭🇳";
		var orig = IntStream.range(0, 1000).mapToObj(String::valueOf).toList();
		Json.write(orig, baos);
		//System.out.println(new String(baos.toByteArray(), "UTF-8"));
		var rt = Json.read(new ByteArrayInputStream(baos.toByteArray()), new StaticType<List<String>>() {
		});
		Assert.assertEquals(rt, orig);
	}

	/**
		Proves that a single {@link JsonWriter} can serialize a stream of concatenated
		objects, and a single {@link JsonParser} can read that stream back, using
		{@link JsonParser#hasValue()} as the loop controller.  Each object is deliberately
		several times larger than the shared IO buffer ({@link CharBufferPool#IO_BUFFER_SIZE}
		chars), so the stream forces many writer buffer flushes and parser buffer refills,
		including refills in the middle of individual objects.
	 */
	@Test
	public void testSingleWriterReaderObjectStream() throws IOException {
		final int objectCount = 200;
		// filler large enough that each serialized object spans multiple IO buffers
		final String filler = "x".repeat(20_000);

		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		try (var writer = Json.newJsonWriter(baos)) {
			for (int i = 0; i < objectCount; i++) {
				writer.visit(ImmutableModel.builder()
						.name("obj-" + i + "-" + filler)
						.count(i)
						.enabled(i % 2 == 0)
						.build());
			}
		}
		byte[] bytes = baos.toByteArray();
		// the stream must be big enough to exercise repeated buffer flushes and refills
		Assert.assertTrue(bytes.length > CharBufferPool.IO_BUFFER_SIZE * 100,
				"stream should span many IO buffer fills, was " + bytes.length + " bytes");
		int count = 0;
		Model<ImmutableModel> immutableModel = Models.get(ImmutableModel.class);
		try (var parser = new JsonParser(Models, new Utf8StreamReader(new ByteArrayInputStream(bytes)),
				JsonConfig.DEFAULT.parserConfig())) {
			while (parser.hasValue()) {
				ImmutableModel m = parser.parse(immutableModel);
				Assert.assertEquals(m.getName(), "obj-" + count + "-" + filler, "name mismatch at object " + count);
				Assert.assertEquals(m.getCount(), count);
				Assert.assertEquals(m.isEnabled(), count % 2 == 0);
				count++;
			}
		}
		Assert.assertEquals(count, objectCount);
	}

	@Test
	public void testStaticTypeStreams() {
		Json json = new Json();
		List<String> listOne = List.of("a","b","c");
		List<String> listTwo = List.of("a","b","c");
		CharArrayWriter writer = new CharArrayWriter();
		try(var jsonWriter = json.newJsonWriter(writer)){
			jsonWriter.visit(listOne);
			jsonWriter.visit(listTwo);
		}
		String jsonStr = writer.toString();
		try(var jsonStream = json.readStream(jsonStr.getBytes(StandardCharsets.UTF_8), new StaticType<List<String>>() {})){
			var results = jsonStream.toList();
			Assert.assertEquals(results.size(), 2);
			Assert.assertEquals(results.get(0), listOne);
			Assert.assertEquals(results.get(1), listTwo);
		}
		try(var jsonStream = json.readStream(new ByteArrayInputStream(jsonStr.getBytes(StandardCharsets.UTF_8)), new StaticType<List<String>>() {})){
			var results = jsonStream.toList();
			Assert.assertEquals(results.size(), 2);
			Assert.assertEquals(results.get(0), listOne);
			Assert.assertEquals(results.get(1), listTwo);
		}
	}
}
