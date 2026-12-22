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
import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.io.FilterReader;
import java.io.FilterWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.testng.Assert;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.StaticType;
import com.bigcloud.djomo.filter.parsers.ExcludeParser;
import com.bigcloud.djomo.io.CharArraySink;
import com.bigcloud.djomo.io.Utf8StreamReader;

/**
 * Tests the Json public helper methods for acquiring configured parsers and
 * writers (newJsonParser and newJsonWriter), and verifies that the read, write,
 * fromString and toString methods delegate to them consistently.
 */
public class JsonHelperTest {
	Json json = new Json();
	ImmutableModel model = ImmutableModel.builder().name("foo").count(4).enabled(true).build();
	String mj = "{\"name\":\"foo\",\"count\":4,\"enabled\":true}";

	@Test
	public void testnewJsonParserReader() {
		try (var parser = json.newJsonParser(new StringReader(mj))) {
			var m = parser.parse(json.models().get(ImmutableModel.class));
			Assert.assertEquals(m.getName(), "foo");
			Assert.assertEquals(m.getCount(), 4);
			Assert.assertTrue(m.isEnabled());
		}
	}

	@Test
	public void testnewJsonParserWithFilters() {
		try (var parser = json.newJsonParser(new StringReader(mj), new ExcludeParser(ImmutableModel.class, "count"))) {
			var m = parser.parse(json.models().get(ImmutableModel.class));
			Assert.assertEquals(m.getName(), "foo");
			Assert.assertEquals(m.getCount(), 0);
		}
	}

	@Test
	public void testnewJsonParserDestination() {
		var destination = ImmutableModel.builder().name("bar").count(9).build();
		try (var parser = json.newJsonParser(new StringReader(mj), destination)) {
			var merged = parser.parse(json.models().get(ImmutableModel.class));
			Assert.assertEquals(merged.getName(), "foo");
			Assert.assertEquals(merged.getCount(), 4);
		}
	}

	@Test
	public void testnewJsonWriterWriter() {
		var writer = new StringWriter();
		try (var visitor = json.newJsonWriter(writer)) {
			visitor.visit(model);
		}
		Assert.assertEquals(writer.toString(), json.toString(model));
	}

	@Test
	public void testnewJsonWriterWriterIndenting() {
		var writer = new StringWriter();
		try (var visitor = json.newJsonWriter(writer, "  ")) {
			visitor.visit(model);
		}
		Assert.assertEquals(writer.toString(), json.toString(model, "  "));
	}

	@Test
	public void testnewJsonWriterSink() {
		var sink = new CharArraySink();
		try (var visitor = json.newJsonWriter(sink)) {
			visitor.visit(model);
		}
		Assert.assertEquals(sink.toString(), json.toString(model));
	}

	@Test
	public void testnewJsonWriterSinkIndenting() {
		var sink = new CharArraySink();
		try (var visitor = json.newJsonWriter(sink, "\t")) {
			visitor.visit(model);
		}
		Assert.assertEquals(sink.toString(), json.toString(model, "\t"));
	}

	@Test
	public void testnewJsonWriterOutputStream() {
		var out = new ByteArrayOutputStream();
		try (var visitor = json.newJsonWriter(out)) {
			visitor.visit(model);
		}
		var parsed = new String(out.toByteArray(), StandardCharsets.UTF_8);
		Assert.assertEquals(parsed, json.toString(model));
	}

	@Test
	public void testParserCloseClosesUnderlyingReader() throws Exception {
		var reader = new TrackingReader(new StringReader(mj));
		try (var parser = json.newJsonParser(reader)) {
			Assert.assertEquals(parser.parse(json.models().get(ImmutableModel.class)).getName(), "foo");
		}
		Assert.assertTrue(reader.closed, "closing the parser must close the underlying reader");
	}

	@Test
	public void testParserCloseClosesInputStream() throws Exception {
		var in = new TrackingInputStream(new ByteArrayInputStream(mj.getBytes(StandardCharsets.UTF_8)));
		try (var parser = json.newJsonParser(in)) {
			Assert.assertEquals(parser.parse(json.models().get(ImmutableModel.class)).getName(), "foo");
		}
		Assert.assertTrue(in.closed, "closing the parser must close the underlying input stream");
	}

	@Test
	public void testParserCloseByteArraySource() {
		try (var parser = json.newJsonParser(mj.getBytes(StandardCharsets.UTF_8))) {
			Assert.assertEquals(parser.parse(json.models().get(ImmutableModel.class)).getName(), "foo");
		}
	}

	@Test
	public void testWriterCloseClosesUnderlyingWriter() throws Exception {
		var writer = new TrackingWriter(new StringWriter());
		try (var visitor = json.newJsonWriter(writer)) {
			visitor.visit(model);
		}
		Assert.assertTrue(writer.closed, "closing the writer must close the underlying writer");
	}

	@Test
	public void testWriterCloseClosesOutputStream() throws Exception {
		var out = new TrackingOutputStream(new ByteArrayOutputStream());
		try (var visitor = json.newJsonWriter(out)) {
			visitor.visit(model);
		}
		Assert.assertTrue(out.closed, "closing the writer must close the underlying output stream");
	}

	@Test
	public void testReadStreamFromReader() {
		// enough values to force the parser to refill its input buffer many times
		var sb = new StringBuilder();
		for (int i = 0; i < 500; i++) {
			if (sb.length() > 0) {
				sb.append('\n');
			}
			sb.append("{\"name\":\"obj-").append(i).append("\",\"count\":").append(i).append(",\"enabled\":true}");
		}
		var reader = new TrackingReader(new StringReader(sb.toString()));
		try (var stream = json.readStream(reader, ImmutableModel.class)) {
			var list = stream.toList();
			Assert.assertEquals(list.size(), 500);
			for (int i = 0; i < list.size(); i++) {
				Assert.assertEquals(list.get(i).getName(), "obj-" + i);
				Assert.assertEquals(list.get(i).getCount(), i);
			}
		}
		Assert.assertTrue(reader.closed, "closing the stream must close the underlying reader");
	}

	@Test
	public void testReadStreamFromInputStream() throws Exception {
		var in = new TrackingInputStream(new ByteArrayInputStream(mj.getBytes(StandardCharsets.UTF_8)));
		try (var stream = json.readStream(in, ImmutableModel.class)) {
			Assert.assertEquals(stream.toList().size(), 1);
		}
		Assert.assertTrue(in.closed, "closing the stream must close the underlying input stream");
	}

	@Test
	public void testReadStreamFromByteArray() {
		byte[] in = (mj + "\n" + mj).getBytes(StandardCharsets.UTF_8);
		try (var stream = json.readStream(in, ImmutableModel.class)) {
			var list = stream.toList();
			Assert.assertEquals(list.size(), 2);
			Assert.assertEquals(list.get(0), list.get(1));
		}
	}

	@Test
	public void testReadStreamEmptySource() {
		try (var stream = json.readStream(new StringReader(""), ImmutableModel.class)) {
			Assert.assertEquals(stream.toList().size(), 0);
		}
	}

	@Test
	public void testReadStreamStaticType() {
		var doc = "{\"a\":\"x\",\"b\":\"y\"}";
		try (var stream = json.readStream(new StringReader(doc), new StaticType<Map<String, String>>() {})) {
			var list = stream.toList();
			Assert.assertEquals(list.size(), 1);
			Assert.assertEquals(list.get(0), Map.of("a", "x", "b", "y"));
		}
	}

	static class TrackingReader extends FilterReader {
		boolean closed;

		TrackingReader(Reader in) {
			super(in);
		}

		@Override
		public void close() throws IOException {
			closed = true;
			super.close();
		}
	}

	static class TrackingInputStream extends FilterInputStream {
		boolean closed;

		TrackingInputStream(InputStream in) {
			super(in);
		}

		@Override
		public void close() throws IOException {
			closed = true;
			super.close();
		}
	}

	static class TrackingWriter extends FilterWriter {
		boolean closed;

		TrackingWriter(Writer out) {
			super(out);
		}

		@Override
		public void close() throws IOException {
			closed = true;
			super.close();
		}
	}

	static class TrackingOutputStream extends FilterOutputStream {
		boolean closed;

		TrackingOutputStream(OutputStream out) {
			super(out);
		}

		@Override
		public void close() throws IOException {
			closed = true;
			super.close();
		}
	}

	@Test
	public void testReadDelegationParity() {
		Assert.assertEquals(json.fromString(mj, ImmutableModel.class), json.read(new StringReader(mj), ImmutableModel.class));
		Assert.assertEquals(json.read(new StringReader(mj), ImmutableModel.class), model);
		try (var reader = new Utf8StreamReader(new ByteArrayInputStream(mj.getBytes(StandardCharsets.UTF_8)))) {
			Assert.assertEquals(json.read(reader, ImmutableModel.class), model);
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}
}