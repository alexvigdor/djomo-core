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
package com.bigcloud.djomo.json;

import java.util.Spliterator;
import java.util.function.Consumer;

import com.bigcloud.djomo.api.Model;

/**
 * A {@link Spliterator} over the sequence of JSON values in a {@link JsonParser}'s
 * input.  {@link #tryAdvance(Consumer)} is driven by {@link JsonParser#hasValue()},
 * parsing each remaining value with the {@link Model} supplied at construction, so
 * the model is looked up once rather than per value.  The spliterator is not
 * splittable: a parser traverses its source sequentially on a single thread, so
 * the spliterator should be used with a sequential stream or loop.  Closing the
 * spliterator closes the parser, which closes the underlying source; the
 * spliterator must not be used after it is closed.
 */
public class JsonParserSpliterator<T> implements Spliterator<T>, AutoCloseable {
	private final JsonParser parser;
	private final Model<T> model;

	/**
	 * Construct a spliterator that parses each remaining value from the parser
	 * with the given model; a null model parses each value as untyped.
	 */
	public JsonParserSpliterator(JsonParser parser, Model<T> model) {
		this.parser = parser;
		this.model = model;
	}

	@Override
	public boolean tryAdvance(Consumer<? super T> action) {
		if (!parser.hasValue()) {
			return false;
		}
		action.accept(model == null ? parseUntyped() : parser.parse(model));
		return true;
	}

	@SuppressWarnings("unchecked")
	private T parseUntyped() {
		return (T) parser.parse();
	}

	@Override
	public Spliterator<T> trySplit() {
		return null;
	}

	@Override
	public long estimateSize() {
		return Long.MAX_VALUE;
	}

	@Override
	public int characteristics() {
		return ORDERED;
	}

	@Override
	public void close() {
		parser.close();
	}
}