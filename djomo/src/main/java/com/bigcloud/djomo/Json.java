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

import com.bigcloud.djomo.annotation.Parse;
import com.bigcloud.djomo.annotation.Visit;
import com.bigcloud.djomo.api.config.JsonConfig;
import com.bigcloud.djomo.api.config.JsonParserConfig;
import com.bigcloud.djomo.api.config.JsonWriterConfig;
import com.bigcloud.djomo.api.Model;
import com.bigcloud.djomo.api.ModelFactory;
import com.bigcloud.djomo.api.NanOutputPolicy;
import com.bigcloud.djomo.api.ParserFilter;
import com.bigcloud.djomo.api.ParserFilterFactory;
import com.bigcloud.djomo.api.VisitorFilter;
import com.bigcloud.djomo.api.VisitorFilterFactory;
import com.bigcloud.djomo.base.AnnotationProcessor;
import com.bigcloud.djomo.io.CharArraySink;
import com.bigcloud.djomo.io.Utf8StreamReader;
import com.bigcloud.djomo.io.Utf8StreamSink;
import com.bigcloud.djomo.io.WriterSink;
import com.bigcloud.djomo.json.IndentingJsonWriter;
import com.bigcloud.djomo.json.JsonParser;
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
 * Note that all read methods consume only the first JSON object found in the provided input source. Trailing content after the
 * end of that first JSON value is not parsed or validated, and the underlying source is not necessarily read to its end; if it
 * matters to the caller that the input source be fully consumed beyond the end of the encountered JSON, that is on the caller to arrange.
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

	public Object read(Reader reader, ParserFilterFactory... filters) {
		return read(reader, (Model) null, filters);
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
			try (var parser = new JsonParser(models, reader, parserConfig, filters)) {
				return (T) parser.parse();
			}
		}
		var m = models;
		try (var parser = new MergeJsonParser(m, reader, parserConfig, destination, filters)) {
			return (T) parser.parse(m.get(destination.getClass()));
		}
	}

	private <T> T read(Reader reader, Model<T> definition, ParserFilterFactory... filters) {
		try (JsonParser parser = new JsonParser(models, reader, parserConfig, filters)) {
			if (definition == null) {
				return (T) parser.parse();
			}
			return (T) parser.parse(definition);
		}
	}

	public Object read(InputStream in, ParserFilterFactory... filters) {
		try(var reader = new Utf8StreamReader(in)){
			return read(reader, filters);
		}
	}

	public <T> T read(InputStream in, Class<T> type, ParserFilterFactory... filters) {
		try(var reader = new Utf8StreamReader(in)){
			return read(reader, type, filters);
		}
	}

	public <T> T read(InputStream in, StaticType<T> type, ParserFilterFactory... filters) {
		try(var reader = new Utf8StreamReader(in)){
			return read(reader, type, filters);
		}
	}

	public Object read(InputStream in, Type type, ParserFilterFactory... filters) {
		try(var reader = new Utf8StreamReader(in)){
			return read(reader, type, filters);
		}
	}

	public <T> T read(InputStream in, T destination, ParserFilterFactory... filters) {
		try(var reader = new Utf8StreamReader(in)){
			return read(reader, destination, filters);
		}
	}

	public Object read(byte[] in, ParserFilterFactory... filters) {
		try(var reader = new Utf8StreamReader(in)){
			return read(reader, filters);
		}
	}

	public <T> T read(byte[] in, Class<T> type, ParserFilterFactory... filters) {
		try(var reader = new Utf8StreamReader(in)){
			return read(reader, type, filters);
		}
	}

	public <T> T read(byte[] in, StaticType<T> type, ParserFilterFactory... filters) {
		try(var reader = new Utf8StreamReader(in)){
			return read(reader, type, filters);
		}
	}

	public Object read(byte[] in, Type type, ParserFilterFactory... filters) {
		try(var reader = new Utf8StreamReader(in)){
			return read(reader, type, filters);
		}
	}

	public <T> T read(byte[] in, T destination, ParserFilterFactory... filters) {
		try(var reader = new Utf8StreamReader(in)){
			return read(reader, destination, filters);
		}
	}

	public void write(Object data, Writer writer, VisitorFilterFactory... filters) {
		try (var jw = new JsonWriter(models, new WriterSink(writer), visitorConfig, filters)) {
			jw.visit(data);
		}
	}

	public void write(Object data, Writer writer, String indentChars, VisitorFilterFactory... filters) {
		try (var jw = new IndentingJsonWriter(models, new WriterSink(writer), visitorConfig, indentChars, filters)) {
			jw.visit(data);
		}
	}

	public void write(Object data, OutputStream out, VisitorFilterFactory... filters) {
		try (var jw = new JsonWriter(models, new Utf8StreamSink(out), visitorConfig, filters)) {
			jw.visit(data);
		}
	}

	public void write(Object data, OutputStream out, String indentChars, VisitorFilterFactory... filters) {
		try (var jw = new IndentingJsonWriter(models, new Utf8StreamSink(out), visitorConfig, indentChars, filters)) {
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
		try (var jw = new JsonWriter(models, sink, visitorConfig, filters)) {
			jw.visit(data);
		}
		return sink.toString();
	}

	public String toString(Object data, String indent, VisitorFilterFactory... filters) {
		var sink = new CharArraySink();
		try (var jw = new IndentingJsonWriter(models, sink, visitorConfig, indent, filters)) {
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
