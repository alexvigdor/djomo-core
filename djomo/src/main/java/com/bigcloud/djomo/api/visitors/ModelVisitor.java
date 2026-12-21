/*******************************************************************************
 * Copyright 2024 Alex Vigdor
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

import com.bigcloud.djomo.api.Model;
import com.bigcloud.djomo.api.Visitor;
import com.bigcloud.djomo.api.VisitorFilter;
import com.bigcloud.djomo.api.VisitorFilterFactory;
import com.bigcloud.djomo.api.VisitorTypedFilterFactory;
import com.bigcloud.djomo.base.BaseVisitorFilter;
import com.bigcloud.djomo.internal.ConcreteType;

/**
 * A visitor filter for a specific model type M; intercepts visits dispatched
 * through the modeled type via the two-argument visit hook.  Use it to
 * transform or replace instances of M during serialization.
 */
@FunctionalInterface
public interface ModelVisitor<M> extends VisitorFilterFactory, VisitorTypedFilterFactory {
	void visitModel(M object, Model<M> model, Visitor visitor);

	@Override
	default VisitorFilter newVisitorFilter() {
		// check for concrete type M on implementation class
		return ConcreteType.tryGet(this.getClass(), 0)
				.map(this::newVisitorFilter)
				.orElseGet(() -> new BaseVisitorFilter() {
					@Override
					public <T> void visit(T object, Model<T> model) {
						ModelVisitor.this.visitModel((M) object, (Model<M>) model, visitor);
					}
				});
	}

	@Override
	default VisitorFilter newVisitorFilter(Class boundingType) {
		return new BaseVisitorFilter() {
			@Override
			public <T> void visit(T object, Model<T> model) {
				if (boundingType.isInstance(object)) {
					ModelVisitor.this.visitModel((M) object, (Model<M>) model, visitor);
				} else {
					visitor.visit(object, model);
				}
			}

		};
	}

}
