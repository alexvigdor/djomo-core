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
package com.bigcloud.djomo.filter.parsers;

import com.bigcloud.djomo.api.ListModel;
import com.bigcloud.djomo.api.ObjectModel;
import com.bigcloud.djomo.base.BaseParserFilter;
import com.bigcloud.djomo.error.ModelException;

/**
 * A {@link com.bigcloud.djomo.base.BaseParserFilter} limiting the nesting depth
 * of parsed objects and lists, throwing a {@link com.bigcloud.djomo.error.ModelException}
 * once the configured maximum is exceeded.  Part of {@link com.bigcloud.djomo.api.config.JsonConfig#DEFAULT}.
 */
public class LimitDepthParser extends BaseParserFilter {
	private final int maxDepth;
	private int depthRemaining;

	public LimitDepthParser(int maxDepth) {
		this.maxDepth = maxDepth;
		this.depthRemaining = maxDepth;
	}

	@Override
	public Object parseObject(ObjectModel model) {
		if (--depthRemaining < 0) {
			throwMaxDepth();
		}
		Object o = parser.parseObject(model);
		++depthRemaining;
		return o;
	}

	@Override
	public Object parseList(ListModel model) {
		if (--depthRemaining < 0) {
			throwMaxDepth();
		}
		Object o = parser.parseList(model);
		++depthRemaining;
		return o;
	}

	public LimitDepthParser clone() {
		LimitDepthParser p = (LimitDepthParser) super.clone();
		p.depthRemaining = maxDepth;
		return p;
	}

	private void throwMaxDepth() {
		throw new ModelException("Maximum nesting depth (" + maxDepth + ") exceeded");
	}

}
