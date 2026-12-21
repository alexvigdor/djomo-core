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

import java.math.BigDecimal;

import com.bigcloud.djomo.api.Visitor;
import com.bigcloud.djomo.api.VisitorFilter;
import com.bigcloud.djomo.api.VisitorFilterFactory;
import com.bigcloud.djomo.base.BaseVisitorFilter;

/**
 * A visitor filter for {@link java.math.BigDecimal} values.  These values flow through the
 * dedicated visitBigDecimal visitor lane rather than the general two-argument
 * {@code visit} hook, so a {@link com.bigcloud.djomo.api.visitors.ModelVisitor}
 * does not see them; use this interface (or a
 * {@link com.bigcloud.djomo.base.BaseVisitorFilter} that overrides
 * visitBigDecimal) for filters that need to inspect or transform BigDecimal values.
 */
@FunctionalInterface
public interface BigDecimalVisitor extends VisitorFilterFactory {
	void visitBigDecimal(BigDecimal value, Visitor visitor);

	@Override
	default VisitorFilter newVisitorFilter() {
		return new BaseVisitorFilter() {
			@Override
			public void visitBigDecimal(BigDecimal value) {
				BigDecimalVisitor.this.visitBigDecimal(value, visitor);
			}
		};
	}
}