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

import java.util.UUID;

import com.bigcloud.djomo.api.Visitor;
import com.bigcloud.djomo.api.VisitorFilter;
import com.bigcloud.djomo.api.VisitorFilterFactory;
import com.bigcloud.djomo.base.BaseVisitorFilter;

/**
 * A visitor filter for {@link UUID} values.
 * 
 * <p>
 * UUID values flow through the dedicated {@code visitUUID} visitor lane
 * rather than the general two-argument {@code visit} hook, so a
 * {@code ModelVisitor} does not see them; use this interface (or a
 * {@link com.bigcloud.djomo.base.BaseVisitorFilter} that overrides
 * {@code visitUUID}) for filters that need to inspect or transform UUID
 * values, for example expanding an identifier to the object it refers to.
 * </p>
 * 
 * @author Alex Vigdor
 *
 */
@FunctionalInterface
public interface UuidVisitor extends VisitorFilterFactory {

	/**
	 * Visit a UUID value, delegating to the given visitor unless the filter
	 * rewrites the value or its type.
	 * 
	 * @param value the UUID being visited
	 * @param visitor the next visitor in the chain
	 */
	void visitUUID(UUID value, Visitor visitor);

	@Override
	default VisitorFilter newVisitorFilter() {
		return new BaseVisitorFilter() {
			@Override
			public void visitUUID(UUID value) {
				UuidVisitor.this.visitUUID(value, visitor);
			}
		};
	}
}
