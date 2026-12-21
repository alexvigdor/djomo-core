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
package com.bigcloud.djomo.api;

/**
 * A {@link ParserFilterFactory} for filters that should only intercept parsing
 * of a specific type or subtype.  {@link #newParserFilter(Class)} produces a
 * filter that intercepts parseObject calls whose model type is assignable to
 * the bounding type and passes through all other types.
 */
public interface ParserTypedFilterFactory {
	ParserFilter newParserFilter(Class<?> boundingType);
}
