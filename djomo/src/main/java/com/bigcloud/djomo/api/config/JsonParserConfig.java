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

import java.util.Arrays;

import com.bigcloud.djomo.api.ParserFilterFactory;

/**
 * Parser-side configuration for read operations: the maximum document size in
 * characters and the set of {@link com.bigcloud.djomo.api.ParserFilterFactory}
 * instances applied to all reads.  Filters configured here run before filters
 * passed ad-hoc as varargs to read methods.
 */
public class JsonParserConfig {
	private final long docLimit;
	private final ParserFilterFactory[] parserFilters;

	public JsonParserConfig(long docLimit, ParserFilterFactory... parserFilters) {
		this.docLimit = docLimit;
		this.parserFilters = parserFilters == null ? new ParserFilterFactory[0]
				: Arrays.copyOf(parserFilters, parserFilters.length);
	}

	public ParserFilterFactory[] mergeParserFilters(ParserFilterFactory... parserFilters) {
		int npfl;
		if (parserFilters == null || (npfl = parserFilters.length) == 0) {
			return getParserFilters();
		}
		var tpfl = this.parserFilters.length;
		if (tpfl == 0) {
			return parserFilters;
		}
		var len = tpfl + npfl;
		var rval = Arrays.copyOf(this.parserFilters, len);
		System.arraycopy(parserFilters, 0, rval, tpfl, npfl);
		return rval;
	}

	public ParserFilterFactory[] getParserFilters() {
		var pf = this.parserFilters;
		var pfl = pf.length;
		if (pfl == 0) {
			return pf;
		}
		return Arrays.copyOf(pf, pfl);
	}

	public long getDocLimit() {
		return docLimit;
	}
}
