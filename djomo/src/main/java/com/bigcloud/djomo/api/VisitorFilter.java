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
 * A filter that intercepts visiting (serialization) for specific models or
 * types.  Extends {@link Visitor}, providing the filter a delegate for the
 * next visitor in the chain, and extends {@link VisitorFilterFactory},
 * allowing the filter to produce itself.  Implementations should generally
 * extend {@link com.bigcloud.djomo.base.BaseVisitorFilter}, which provides
 * pass-through behavior for all visit methods and safe cloning between write
 * operations.
 */
public interface VisitorFilter extends Visitor, VisitorFilterFactory {
	void filter(Visitor visitor);
}
