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

import java.math.BigInteger;

import com.bigcloud.djomo.api.Parser;
import com.bigcloud.djomo.api.ParserFilter;
import com.bigcloud.djomo.api.ParserFilterFactory;
import com.bigcloud.djomo.base.BaseParserFilter;

/**
 * A functional interface for parsing {@link java.math.BigInteger} values; acts as a
 * {@link com.bigcloud.djomo.api.ParserFilterFactory} producing filters
 * that intercept the parser's parseBigInteger lane.
 */
@FunctionalInterface
public interface BigIntegerParser extends ParserFilterFactory {
	BigInteger parseBigInteger(Parser parser);

	@Override
	default ParserFilter newParserFilter() {
		return new BaseParserFilter() {
			@Override
			public BigInteger parseBigInteger() {
				return BigIntegerParser.this.parseBigInteger(parser);
			}

		};
	}
}