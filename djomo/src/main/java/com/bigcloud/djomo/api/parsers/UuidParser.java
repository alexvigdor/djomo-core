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

import java.util.UUID;

import com.bigcloud.djomo.api.Parser;
import com.bigcloud.djomo.api.ParserFilter;
import com.bigcloud.djomo.api.ParserFilterFactory;
import com.bigcloud.djomo.base.BaseParserFilter;

/**
 * A parser filter for {@link UUID} values.
 * 
 * <p>
 * UUID values flow through the dedicated {@code parseUUID} parser lane
 * rather than the general model-based {@code parse} hook, so a
 * {@code ModelParser} does not see them; use this interface (or a
 * {@link com.bigcloud.djomo.base.BaseParserFilter} that overrides
 * {@code parseUUID}) for filters that need to inspect or transform UUID
 * values.
 * </p>
 * 
 * @author Alex Vigdor
 *
 */
@FunctionalInterface
public interface UuidParser extends ParserFilterFactory {

	/**
	 * Parse a UUID value, delegating to the given parser unless the filter
	 * rewrites the value.
	 * 
	 * @param parser the next parser in the chain
	 * @return the parsed UUID
	 */
	UUID parseUUID(Parser parser);

	@Override
	default ParserFilter newParserFilter() {
		return new BaseParserFilter() {
			@Override
			public UUID parseUUID() {
				return UuidParser.this.parseUUID(parser);
			}
		};
	}
}
