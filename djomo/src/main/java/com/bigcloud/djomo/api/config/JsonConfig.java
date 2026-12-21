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
package com.bigcloud.djomo.api.config;

import com.bigcloud.djomo.api.NanOutputPolicy;
import com.bigcloud.djomo.filter.parsers.LimitDepthParser;
import com.bigcloud.djomo.filter.visitors.LimitDepthVisitor;

/**
 * Bundles the parser-side and writer-side configuration for a
 * {@link com.bigcloud.djomo.Json} instance: document size limit and parser
 * filters, and NaN output policy and visitor filters.  Use {@link #DEFAULT}
 * for safe defaults, {@link #UNBOUNDED} for maximum throughput with trusted
 * input and output, or construct directly from {@link JsonParserConfig} and
 * {@link JsonWriterConfig}.
 */
public record JsonConfig(JsonParserConfig parserConfig, JsonWriterConfig writerConfig) {
	/**
	 * Default configuration limits parser to 64 million chars and 1000 levels of depth, 
	 * and throws an exception if NaN or Infinity values are encountered during writing.
	 */
	public static final JsonConfig DEFAULT = new JsonConfig(
			new JsonParserConfig(64 * 1024 * 1024, new LimitDepthParser(1000)),
			new JsonWriterConfig(NanOutputPolicy.NAN_THROWS, new LimitDepthVisitor(1000)));
	/**
	 * Unbounded configuration for maximum speed with trusted input and output.  
	 * No document size or depth limits are enforced, and NaN and Infinity values are written as null.
	 */
	public static final JsonConfig UNBOUNDED = new JsonConfig(
			new JsonParserConfig(-1),
			new JsonWriterConfig(NanOutputPolicy.NAN_AS_NULL));
}
