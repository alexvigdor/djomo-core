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

public record JsonParserConfig(int docLimit, ParserFilterFactory... parserFilters) {
	public ParserFilterFactory[] mergeParserFilters(ParserFilterFactory... parserFilters) {
		int npfl;
		if (parserFilters == null || (npfl = parserFilters.length) == 0) {
			return this.parserFilters;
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
}
