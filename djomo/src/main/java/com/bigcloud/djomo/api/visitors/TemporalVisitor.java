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
package com.bigcloud.djomo.api.visitors;

import java.time.temporal.TemporalAccessor;

import com.bigcloud.djomo.api.Visitor;
import com.bigcloud.djomo.api.VisitorFilter;
import com.bigcloud.djomo.api.VisitorFilterFactory;
import com.bigcloud.djomo.api.VisitorTypedFilterFactory;
import com.bigcloud.djomo.base.BaseVisitorFilter;
import com.bigcloud.djomo.internal.ConcreteType;

/**
 * A visitor filter for temporal values.
 * 
 * <p>
 * Temporal values such as {@link java.time.Instant} and
 * {@link java.time.LocalDate} flow through the dedicated
 * {@code visitTemporal} visitor lane rather than the general two-argument
 * {@code visit} hook, so a {@code ModelVisitor} does not see them; use
 * this interface (or a
 * {@link com.bigcloud.djomo.base.BaseVisitorFilter} that overrides
 * {@code visitTemporal}) for filters that need to inspect or transform
 * temporal values.
 * </p>
 * 
 * <p>
 * The type parameter names the concrete temporal type the filter handles,
 * for example {@code TemporalVisitor<Instant>}; a lambda expression must be
 * assigned to a typed form so the value parameter has a concrete type. The
 * untyped {@link #newVisitorFilter()} factory applies the filter to every
 * temporal value in the stream, so it is only safe when the stream is known
 * to contain values of the named type (or subtypes); use
 * {@link #newVisitorFilter(Class)} to bound the filter to a concrete type
 * and pass other temporal values through unchanged.
 * </p>
 * 
 * @author Alex Vigdor
 *
 * @param <T> the concrete temporal type the filter handles
 *
 */
@FunctionalInterface
public interface TemporalVisitor<T extends TemporalAccessor> extends VisitorFilterFactory, VisitorTypedFilterFactory {

	/**
	 * Visit a temporal value, delegating to the given visitor unless the
	 * filter rewrites the value or its type.
	 * 
	 * @param time the temporal value being visited
	 * @param visitor the next visitor in the chain
	 */
	void visitTemporal(T time, Visitor visitor);

	@Override
	default VisitorFilter newVisitorFilter() {
		// check for concrete type T on implementation class
		return ConcreteType.tryGet(this.getClass(), 0)
				.map(this::newVisitorFilter)
				.orElseGet(() -> new BaseVisitorFilter() {
					@Override
					public <X extends TemporalAccessor> void visitTemporal(X time) {
						TemporalVisitor.this.visitTemporal((T) time, visitor);
					}
				});
	}

	@Override
	default VisitorFilter newVisitorFilter(Class<?> boundingType) {
		return new BaseVisitorFilter() {
			@Override
			public <X extends TemporalAccessor> void visitTemporal(X time) {
				if (boundingType.isInstance(time)) {
					TemporalVisitor.this.visitTemporal((T) time, visitor);
				} else {
					visitor.visitTemporal(time);
				}
			}

		};
	}

}
