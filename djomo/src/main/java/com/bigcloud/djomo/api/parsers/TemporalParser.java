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
package com.bigcloud.djomo.api.parsers;

import java.time.temporal.TemporalAccessor;

import com.bigcloud.djomo.api.Parser;
import com.bigcloud.djomo.api.ParserFilter;
import com.bigcloud.djomo.api.ParserFilterFactory;
import com.bigcloud.djomo.api.ParserTypedFilterFactory;
import com.bigcloud.djomo.api.TemporalType;
import com.bigcloud.djomo.base.BaseParserFilter;
import com.bigcloud.djomo.internal.ConcreteType;

/**
 * A parser filter for temporal values.
 * 
 * <p>
 * Temporal values such as {@link java.time.Instant} and
 * {@link java.time.LocalDate} flow through the dedicated
 * {@code parseTemporal} parser lane rather than the general model-based
 * {@code parse} hook, so a {@code ModelParser} does not see them; use
 * this interface (or a
 * {@link com.bigcloud.djomo.base.BaseParserFilter} that overrides
 * {@code parseTemporal}) for filters that need to inspect or transform
 * temporal values.
 * </p>
 * 
 * <p>
 * The type parameter names the concrete temporal type the filter handles,
 * for example {@code TemporalParser<Instant>}; a lambda expression must be
 * assigned to a typed form so the value parameter has a concrete type. The
 * untyped {@link #newParserFilter()} factory applies the filter to every
 * temporal value in the stream, so it is only safe when the stream is known
 * to contain values of the named type (or subtypes); use
 * {@link #newParserFilter(Class)} to bound the filter to a concrete type
 * and pass other temporal values through unchanged.
 * </p>
 * 
 * @author Alex Vigdor
 *
 * @param <T> the concrete temporal type the filter handles
 *
 */
@FunctionalInterface
public interface TemporalParser<T extends TemporalAccessor> extends ParserFilterFactory, ParserTypedFilterFactory {

	/**
	 * Parse a temporal value of the given type, delegating to the given
	 * parser unless the filter rewrites the value.
	 * 
	 * @param type the expected temporal type, as declared by the model
	 * @param parser the next parser in the chain
	 * @return the parsed temporal value
	 */
	T parseTemporal(TemporalType<T> type, Parser parser);

	@Override
	default ParserFilter newParserFilter() {
		// check for concrete type T on implementation class
		return ConcreteType.tryGet(this.getClass(), 0)
				.map(this::newParserFilter)
				.orElseGet(() -> new BaseParserFilter() {
					@Override
					public <X extends TemporalAccessor> X parseTemporal(TemporalType<X> type) {
						return (X) TemporalParser.this.parseTemporal((TemporalType<T>) type, parser);
					}
				});
	}

	@Override
	default ParserFilter newParserFilter(Class<?> boundingType) {
		return new BaseParserFilter() {
			@Override
			public <X extends TemporalAccessor> X parseTemporal(TemporalType<X> type) {
				if (boundingType.isAssignableFrom(type.getTemporalClass())) {
					return (X) TemporalParser.this.parseTemporal((TemporalType<T>) type, parser);
				}
				return parser.parseTemporal(type);
			}

		};
	}

}
