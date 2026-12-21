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

import java.math.BigInteger;

import com.bigcloud.djomo.api.Visitor;
import com.bigcloud.djomo.api.VisitorFilter;
import com.bigcloud.djomo.api.VisitorFilterFactory;
import com.bigcloud.djomo.base.BaseVisitorFilter;

/**
 * A visitor filter for {@link java.math.BigInteger} values.  These values flow through the
 * dedicated visitBigInteger visitor lane rather than the general two-argument
 * {@code visit} hook, so a {@link com.bigcloud.djomo.api.visitors.ModelVisitor}
 * does not see them; use this interface (or a
 * {@link com.bigcloud.djomo.base.BaseVisitorFilter} that overrides
 * visitBigInteger) for filters that need to inspect or transform BigInteger values.
 */
@FunctionalInterface
public interface BigIntegerVisitor extends VisitorFilterFactory {
	void visitBigInteger(BigInteger value, Visitor visitor);

	@Override
	default VisitorFilter newVisitorFilter() {
		return new BaseVisitorFilter() {
			@Override
			public void visitBigInteger(BigInteger value) {
				BigIntegerVisitor.this.visitBigInteger(value, visitor);
			}
		};
	}
}