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
package com.bigcloud.djomo.filter.visitors;

import com.bigcloud.djomo.base.BaseVisitorFilter;

/**
 * A {@link com.bigcloud.djomo.base.BaseVisitorFilter} limiting the nesting depth
 * of visited objects and lists, throwing a
 * {@link com.bigcloud.djomo.error.ModelException} once the configured maximum is
 * exceeded.  Part of {@link com.bigcloud.djomo.api.config.JsonConfig#DEFAULT}.
 */
public class LimitDepthVisitor extends BaseVisitorFilter {
	private final int maxDepth;
	private int depthRemaining;

	public LimitDepthVisitor(int maxDepth) {
		this.maxDepth = maxDepth;
		this.depthRemaining = maxDepth;
	}

	@Override
	public <T> void visitList(T model, com.bigcloud.djomo.api.ListModel<T> definition) {
		if (--depthRemaining < 0) {
			throwMaxDepth();
		}
		super.visitList(model, definition);
		++depthRemaining;
	}

	@Override
	public <T> void visitObject(T model, com.bigcloud.djomo.api.ObjectModel<T> definition) {
		if (--depthRemaining < 0) {
			throwMaxDepth();
		}
		super.visitObject(model, definition);
		++depthRemaining;
	}

	public LimitDepthVisitor clone() {
		LimitDepthVisitor p = (LimitDepthVisitor) super.clone();
		p.depthRemaining = maxDepth;
		return p;
	}

	private void throwMaxDepth() {
		throw new com.bigcloud.djomo.error.ModelException("Maximum nesting depth (" + maxDepth + ") exceeded");
	}

}
