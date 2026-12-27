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
package com.bigcloud.djomo;

import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.StringReader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.util.ArrayDeque;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import com.bigcloud.djomo.annotation.Parse;
import com.bigcloud.djomo.annotation.Visit;
import com.bigcloud.djomo.api.config.JsonConfig;
import com.bigcloud.djomo.api.config.JsonParserConfig;
import com.bigcloud.djomo.api.config.JsonWriterConfig;
import com.bigcloud.djomo.api.Model;
import com.bigcloud.djomo.api.CharSink;
import com.bigcloud.djomo.api.ModelFactory;
import com.bigcloud.djomo.api.NanOutputPolicy;
import com.bigcloud.djomo.api.ParserFilter;
import com.bigcloud.djomo.api.ParserFilterFactory;
import com.bigcloud.djomo.api.VisitorFilter;
import com.bigcloud.djomo.api.VisitorFilterFactory;
import com.bigcloud.djomo.base.AnnotationProcessor;
import com.bigcloud.djomo.json.BaseJsonWriter;
import com.bigcloud.djomo.io.CharArraySink;
import com.bigcloud.djomo.io.Utf8StreamReader;
import com.bigcloud.djomo.io.Utf8StreamSink;
import com.bigcloud.djomo.io.WriterSink;
import com.bigcloud.djomo.json.IndentingJsonWriter;
import com.bigcloud.djomo.json.JsonParser;
import com.bigcloud.djomo.json.JsonParserSpliterator;
import com.bigcloud.djomo.json.JsonWriter;
import com.bigcloud.djomo.json.MergeJsonParser;
/**
 * <p>
 * Primary high-level utility class for djomo, used to read JSON data from byte arrays, input streams, readers or strings into java object models, 
 * and to write java object models out to JSON via binary streams, character streams or as strings.
 * </p><p>
 * The core Json implementation offers basic, efficient default handling for many data types. Read and write operations can be customized by applying
 * {@link ParserFilter} and {@link VisitorFilter} instances that will intercept the call stack and can extend or modify the behavior of the parser or serializer.
 * </p><p>
 * Json supports two approaches to applying {@link ParserFilter} and {@link VisitorFilter} to read and write operations; they can be applied ad-hoc to 
 * any read or write operation as varargs passed at the end of the method call.  They can also be wired into the Json object permanently
 * for full-time use by using a Json.JsonBuilder; it offers visit() and parse() methods for registering filters, and a scan() method for processing 
 * {@link Visit} and {@link Parse} annotations to construct filters.  The order of filters
 * matters; filters are invoked in the order they are added or declared.  Filters attached via a {@link JsonConfig} or builder are executed 
 * before filters passed in as varargs to an individual read or write operation.
 * </p><p>
 * Json is a lightweight object that relies on an underlying {@link Models} object; you can share the same Models object across multiple Json
 * instances that have been configured with different filters. To add support for data types that don't work with djomo out of the box,
 * you can add a custom {@link ModelFactory} to the {@link Models} passed into the Json, or you can use Filters to apply custom logic to this Json.
 * </p><p>
 * Overall configuration, including default filters, is supplied via a {@link JsonConfig}, which bundles a {@link JsonParserConfig}
 * and a {@link JsonWriterConfig}. The parser config carries a document size limit and the set of {@link ParserFilter}s applied to
 * read operations; the writer config carries the NaN output policy and the set of {@link VisitorFilter}s applied to write operations.
 * Two presets are provided: {@link JsonConfig#DEFAULT} limits input documents to 64 million characters and nesting depth to 1000
 * on both parse and write (via {@link com.bigcloud.djomo.filter.parsers.LimitDepthParser} and
 * {@link com.bigcloud.djomo.filter.visitors.LimitDepthVisitor}), and throws on NaN and Infinity output; {@link JsonConfig#UNBOUNDED}
 * enforces no document size or depth limits for maximum speed with trusted input and output, and writes NaN and Infinity values as null.
 * Custom configurations can be passed to the {@link Json} constructors or to {@link #builder(JsonConfig)}.
 * </p><p>
 * The read, write, fromString and toString operations delegate to the {@link #newJsonParser} and {@link #newJsonWriter} helper
 * methods, which are public so callers can acquire configured parsers and writers directly with per-operation filters; the caller
 * is responsible for closing what it acquires.  Closing a parser closes its underlying source, and closing a writer closes its
 * underlying output.
 * </p><p>
 * Stream handling: the read methods parse a single value, then close the source.  The readStream methods return a sequential
 * {@link java.util.stream.Stream} that consumes the source fully, if the stream is fully traversed; it is the caller's 
 * responsibility to close the stream, for example with try-with-resources, which closes the parser and source. 
 * With a bare {@link JsonParser}, how many values to parse is up to the owner; use
 * {@link JsonParser#hasValue()} to detect the end of the stream, and the caller must close the parser.
 * </p>
 * 
 * @author Alex Vigdor
 *
 */
public class Json {

	private final Models models;
	private final AnnotationProcessor annotationProcessor;
	private final JsonParserConfig parserConfig;
	private final JsonWriterConfig visitorConfig;

	public Json() {
		this(new Models());
	}

	public Json(JsonConfig config) {
		this(new Models(), config);
	}

	public Json(Models models) {
		this(models, JsonConfig.DEFAULT, new AnnotationProcessor(models));
	}

	public Json(Models models, JsonConfig config) {
		this(models, config, new AnnotationProcessor(models));
	}

	public Json(Models models, JsonConfig config, AnnotationProcessor annotationProcessor) {
		this.models = models;
		this.parserConfig = config.parserConfig();
		this.visitorConfig = config.writerConfig();
		this.annotationProcessor = annotationProcessor;
	}

	public Models models() {
		return models;
	}

	/**
	 * Acquire a {@link JsonParser} that reads from the given character source,
	 * using this Json's models and parser config.  The caller is responsible for
	 * closing the returned parser; closing closes the underlying reader and
	 * releases the parser's pooled buffers.
	 */
	public JsonParser newJsonParser(Reader reader, ParserFilterFactory... filters) {
		return new JsonParser(models, reader, parserConfig, filters);
	}

	/**
	 * Acquire a {@link JsonParser} that reads JSON from the given byte stream,
	 * decoding it as UTF-8, using this Json's models and parser config.  The
	 * caller is responsible for closing the returned parser; closing closes the
	 * underlying stream and releases the parser's pooled buffers.
	 */
	public JsonParser newJsonParser(InputStream in, ParserFilterFactory... filters) {
		return newJsonParser(new Utf8StreamReader(in), filters);
	}

	/**
	 * Acquire a {@link JsonParser} that reads JSON from the given byte array,
	 * decoding it as UTF-8, using this Json's models and parser config.  The
	 * caller is responsible for closing the returned parser; closing releases
	 * the parser's pooled buffers.
	 */
	public JsonParser newJsonParser(byte[] in, ParserFilterFactory... filters) {
		return newJsonParser(new Utf8StreamReader(in), filters);
	}

	/**
	 * Acquire a merge parser that populates the given destination object in place
	 * rather than constructing new instances, using this Json's models and parser
	 * config.  The caller is responsible for closing the returned parser; closing
	 * closes the underlying reader and releases the parser's pooled buffers.
	 */
	public <D> JsonParser newJsonParser(Reader reader, D destination, ParserFilterFactory... filters) {
		return new MergeJsonParser(models, reader, parserConfig, destination, filters);
	}

	/**
	 * Acquire a writer that serializes objects to the given character sink as JSON,
	 * using this Json's models and writer config.  The caller is responsible for
	 * closing the returned writer; closing flushes the final characters to the sink,
	 * closes the sink, and releases pooled buffers, and must not be skipped or the
	 * JSON output will be incomplete.
	 */
	public BaseJsonWriter newJsonWriter(CharSink sink, VisitorFilterFactory... filters) {
		return new JsonWriter(models, sink, visitorConfig, filters);
	}

	/**
	 * Acquire an indenting writer that serializes objects to the given character
	 * sink as pretty-printed JSON, using this Json's models and writer config.
	 * The caller is responsible for closing the returned writer.
	 */
	public BaseJsonWriter newJsonWriter(CharSink sink, String indentChars, VisitorFilterFactory... filters) {
		return new IndentingJsonWriter(models, sink, visitorConfig, indentChars, filters);
	}

	/**
	 * Acquire a writer that serializes objects as JSON to the given writer, using
	 * this Json's models and writer config.  The caller is responsible for closing
	 * the returned writer; closing flushes the final characters, closes the
	 * underlying writer, and releases pooled buffers.
	 */
	public BaseJsonWriter newJsonWriter(Writer writer, VisitorFilterFactory... filters) {
		return newJsonWriter(new WriterSink(writer), filters);
	}

	/**
	 * Acquire an indenting writer that serializes objects as pretty-printed JSON
	 * to the given writer, using this Json's models and writer config.  The caller
	 * is responsible for closing the returned writer.
	 */
	public BaseJsonWriter newJsonWriter(Writer writer, String indentChars, VisitorFilterFactory... filters) {
		return newJsonWriter(new WriterSink(writer), indentChars, filters);
	}

	/**
	 * Acquire a writer that serializes objects as JSON to the given byte stream,
	 * using this Json's models and writer config.  The caller is responsible for
	 * closing the returned writer; closing flushes the final characters, closes
	 * the underlying stream, and releases pooled buffers.
	 */
	public BaseJsonWriter newJsonWriter(OutputStream out, VisitorFilterFactory... filters) {
		return newJsonWriter(new Utf8StreamSink(out), filters);
	}

	/**
	 * Acquire an indenting writer that serializes objects as pretty-printed JSON
	 * to the given byte stream, using this Json's models and writer config.  The
	 * caller is responsible for closing the returned writer.
	 */
	public BaseJsonWriter newJsonWriter(OutputStream out, String indentChars, VisitorFilterFactory... filters) {
		return newJsonWriter(new Utf8StreamSink(out), indentChars, filters);
	}

	public Object read(Reader reader, ParserFilterFactory... filters) {
		try (var parser = newJsonParser(reader, filters)) {
			return parser.parse();
		}
	}

	public <T> T read(Reader reader, Class<T> type, ParserFilterFactory... filters) {
		Model<T> model = models.get(type);
		return (T) read(reader, model, filters);
	}

	public <T> T read(Reader reader, StaticType<T> type, ParserFilterFactory... filters) {
		Model<T> model = models.get(type);
		return type.getStaticType().cast(read(reader, model, filters));
	}

	public Object read(Reader reader, Type type, ParserFilterFactory... filters) {
		Model<?> model = models.get(type);
		return read(reader, model, filters);
	}

	public <T> T read(Reader reader, T destination, ParserFilterFactory... filters) {
		if(destination == null) {
			try (var parser = newJsonParser(reader)) {
				return (T) parser.parse();
			}
		}
		Model<T> model = (Model<T>) models.get(destination.getClass());
		try (var parser = newJsonParser(reader, destination, filters)) {
			return parser.parse(model);
		}
	}

	private <T> T read(Reader reader, Model<T> definition, ParserFilterFactory... filters) {
		return read(newJsonParser(reader, filters), definition);
	}

	private <T> T read(JsonParser parser, Model<T> definition) {
		try (parser) {
			if (definition == null) {
				return (T) parser.parse();
			}
			return parser.parse(definition);
		}
	}

	public Object read(InputStream in, ParserFilterFactory... filters) {
		try (var parser = newJsonParser(in, filters)) {
			return parser.parse();
		}
	}

	public <T> T read(InputStream in, Class<T> type, ParserFilterFactory... filters) {
		return read(newJsonParser(in, filters), models.get(type));
	}

	public <T> T read(InputStream in, StaticType<T> type, ParserFilterFactory... filters) {
		return type.getStaticType().cast(read(newJsonParser(in, filters), models.get(type)));
	}

	public Object read(InputStream in, Type type, ParserFilterFactory... filters) {
		return read(newJsonParser(in, filters), models.get(type));
	}

	public <T> T read(InputStream in, T destination, ParserFilterFactory... filters) {
		// the parser created below closes the Utf8StreamReader wrapper, so it cannot leak
		return read(new Utf8StreamReader(in), destination, filters);
	}

	public Object read(byte[] in, ParserFilterFactory... filters) {
		try (var parser = newJsonParser(in, filters)) {
			return parser.parse();
		}
	}

	public <T> T read(byte[] in, Class<T> type, ParserFilterFactory... filters) {
		return read(newJsonParser(in, filters), models.get(type));
	}

	public <T> T read(byte[] in, StaticType<T> type, ParserFilterFactory... filters) {
		return type.getStaticType().cast(read(newJsonParser(in, filters), models.get(type)));
	}

	public Object read(byte[] in, Type type, ParserFilterFactory... filters) {
		return read(newJsonParser(in, filters), models.get(type));
	}

	public <T> T read(byte[] in, T destination, ParserFilterFactory... filters) {
		// the parser created below closes the Utf8StreamReader wrapper, so it cannot leak
		return read(new Utf8StreamReader(in), destination, filters);
	}

	/**
	 * Read a sequential stream of all the JSON values in the given character source
	 * as objects of the given type.  Close the stream when done, for example with
	 * try-with-resources; closing it closes the parser and source.  A malformed
	 * value throws from the operation that encounters it, without closing the
	 * stream.
	 */
	public <T> Stream<T> readStream(Reader reader, Class<T> type, ParserFilterFactory... filters) {
		Model<T> model = models.get(type);
		return readStream(newJsonParser(reader, filters), model);
	}

	/**
	 * Read a sequential stream of all the JSON values in the given character source
	 * as objects of the given static type; see {@link #readStream(Reader, Class,
	 * com.bigcloud.djomo.api.ParserFilterFactory...)}.
	 */
	public <T> Stream<T> readStream(Reader reader, StaticType<T> type, ParserFilterFactory... filters) {
		Model<T> model = models.get(type);
		return readStream(newJsonParser(reader, filters), model);
	}

	/**
	 * Read a sequential stream of all the JSON values in the given byte stream,
	 * decoded as UTF-8, as objects of the given type; see {@link #readStream(Reader,
	 * Class, com.bigcloud.djomo.api.ParserFilterFactory...)}.
	 */
	public <T> Stream<T> readStream(InputStream in, Class<T> type, ParserFilterFactory... filters) {
		Model<T> model = models.get(type);
		return readStream(newJsonParser(in, filters), model);
	}

	/**
	 * Read a sequential stream of all the JSON values in the given byte stream,
	 * decoded as UTF-8, as objects of the given static type; see {@link
	 * #readStream(Reader, Class, com.bigcloud.djomo.api.ParserFilterFactory...)}.
	 */
	public <T> Stream<T> readStream(InputStream in, StaticType<T> type, ParserFilterFactory... filters) {
		Model<T> model = models.get(type);
		return readStream(newJsonParser(in, filters), model);
	}

	/**
	 * Read a sequential stream of all the JSON values in the given byte array,
	 * decoded as UTF-8, as objects of the given type; see {@link #readStream(Reader,
	 * Class, com.bigcloud.djomo.api.ParserFilterFactory...)}.
	 */
	public <T> Stream<T> readStream(byte[] in, Class<T> type, ParserFilterFactory... filters) {
		Model<T> model = models.get(type);
		return readStream(newJsonParser(in, filters), model);
	}

	/**
	 * Read a sequential stream of all the JSON values in the given byte array,
	 * decoded as UTF-8, as objects of the given static type; see {@link
	 * #readStream(Reader, Class, com.bigcloud.djomo.api.ParserFilterFactory...)}.
	 */
	public <T> Stream<T> readStream(byte[] in, StaticType<T> type, ParserFilterFactory... filters) {
		Model<T> model = models.get(type);
		return readStream(newJsonParser(in, filters), model).map(type.getStaticType()::cast);
	}

	private <T> Stream<T> readStream(JsonParser parser, Model<T> model) {
		return StreamSupport.stream(new JsonParserSpliterator<T>(parser, model), false).onClose(parser::close);
	}

	public void write(Object data, Writer writer, VisitorFilterFactory... filters) {
		try (var jw = newJsonWriter(writer, filters)) {
			jw.visit(data);
		}
	}

	public void write(Object data, Writer writer, String indentChars, VisitorFilterFactory... filters) {
		try (var jw = newJsonWriter(writer, indentChars, filters)) {
			jw.visit(data);
		}
	}

	public void write(Object data, OutputStream out, VisitorFilterFactory... filters) {
		try (var jw = newJsonWriter(out, filters)) {
			jw.visit(data);
		}
	}

	public void write(Object data, OutputStream out, String indentChars, VisitorFilterFactory... filters) {
		try (var jw = newJsonWriter(out, indentChars, filters)) {
			jw.visit(data);
		}
	}

	public Object fromString(String json, ParserFilterFactory... filters) {
		return read(new StringReader(json), filters);
	}

	public <T> T fromString(String json, Class<T> type, ParserFilterFactory... filters) {
		return read(new StringReader(json), type, filters);
	}

	public <T> T fromString(String json, StaticType<T> type, ParserFilterFactory... filters) {
		return read(new StringReader(json), type, filters);
	}

	public Object fromString(String json, Type type, ParserFilterFactory... filters) {
		return read(new StringReader(json), type, filters);
	}

	public <T> T fromString(String json, T destination, ParserFilterFactory... filters) {
		return read(new StringReader(json), destination, filters);
	}

	public String toString(Object data, VisitorFilterFactory... filters) {
		var sink = new CharArraySink();
		try (var jw = newJsonWriter(sink, filters)) {
			jw.visit(data);
		}
		return sink.toString();
	}

	public String toString(Object data, String indent, VisitorFilterFactory... filters) {
		var sink = new CharArraySink();
		try (var jw = newJsonWriter(sink, indent, filters)) {
			jw.visit(data);
		}
		return sink.toString();
	}

	public static JsonBuilder builder() {
		return builder(JsonConfig.DEFAULT);
	}

	public static JsonBuilder builder(JsonConfig config) {
		return new JsonBuilder(config);
	}

	public AnnotationProcessor getAnnotationProcessor() {
		return annotationProcessor;
	}

	/**
	 * Builder to customize a Json with a {@link Models}, and any number of {@link VisitorFilter} and {@link ParserFilter}.
	 * Order of filters matters; filters will be invoked in the order added or declared in a scanned class.
	 */
	public static class JsonBuilder {
		Models models;
		ArrayDeque<Object> stages = new ArrayDeque<>();
		ArrayDeque<Object> dependencies = new ArrayDeque<>();
		NanOutputPolicy nanOutputPolicy = NanOutputPolicy.NAN_THROWS;
		long docLimit = -1;

		public JsonBuilder(JsonConfig config) {
			docLimit = config.parserConfig().getDocLimit();
			nanOutputPolicy = config.writerConfig().getNanOutputPolicy();
			for(var pf: config.parserConfig().getParserFilters()) {
				stages.add(pf);
			}
			for(var vf: config.writerConfig().getVisitorFilters()) {
				stages.add(vf);
			}
		}

		public JsonBuilder models(Models models) {
			this.models = models;
			return this;
		}

		public JsonBuilder visit(VisitorFilterFactory... filters) {
			for (VisitorFilterFactory v : filters) {
				stages.add(v);
			}
			return this;
		}

		public JsonBuilder parse(ParserFilterFactory... filters) {
			for (ParserFilterFactory p : filters) {
				stages.add(p);
			}
			return this;
		}

		public JsonBuilder nanOutputPolicy(NanOutputPolicy nanOutputPolicy) {
			this.nanOutputPolicy = nanOutputPolicy;
			return this;
		}

		public JsonBuilder docLimit(long docLimit) {
			this.docLimit = docLimit;
			return this;
		}

		/**
		 * Provide user-defined objects to be made available for injection by type in filter constructors
		 * 
		 * @param dependencies one or more user-defined objects
		 * @return this builder
		 */
		public JsonBuilder inject(Object... dependencies) {
			for(Object o: dependencies) {
				this.dependencies.add(o);
			}
			return this;
		}

		/**
		 * Scan java classes for {@link com.bigcloud.djomo.annotation.Visit} and {@link com.bigcloud.djomo.annotation.Parse} annotations, load and attach declared filters to the built Json instance
		 * 
		 * @param classes The java classes to scan for {@literal @Parse} and {@literal @Visit} annotations
		 * @return this builder
		 */
		public JsonBuilder scan(Class<?>... classes) {
			for (Class c : classes) {
				stages.add(c);
			}
			return this;
		}

		public Json build() {
			Models m = models == null ? new Models() : models;
			AnnotationProcessor processor = new AnnotationProcessor(m, dependencies.toArray());
			ArrayDeque<VisitorFilterFactory> visitorFilters = new ArrayDeque<>();
			ArrayDeque<ParserFilterFactory> parserFilters = new ArrayDeque<>();
			for(Object stage: stages) {
				if(stage instanceof VisitorFilterFactory f) {
					visitorFilters.add(f);
				}
				else if(stage instanceof ParserFilterFactory f) {
					parserFilters.add(f);
				}
				else if(stage instanceof Class c) {
					for (VisitorFilterFactory v : processor.visitorFilters(c)) {
						visitorFilters.add(v);
					}
					for (ParserFilterFactory f : processor.parserFilters(c)) {
						parserFilters.add(f);
					}
				}
			}
			return new Json(m,
					new JsonConfig(new JsonParserConfig(docLimit, parserFilters.toArray(new ParserFilterFactory[0])),
							new JsonWriterConfig(nanOutputPolicy, visitorFilters.toArray(new VisitorFilterFactory[0]))), processor);
		}
	}
}
