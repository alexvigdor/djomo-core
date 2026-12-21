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
 * Factory producing {@link VisitorFilter} instances for write operations.
 * Factories are registered on a {@link com.bigcloud.djomo.Json} with
 * {@link com.bigcloud.djomo.Json.JsonBuilder#visit(VisitorFilterFactory...)}
 * or passed as varargs to individual write operations.  Order matters: filters
 * are invoked in the order configured, with filters attached via
 * {@link com.bigcloud.djomo.api.config.JsonWriterConfig} (or the builder)
 * running before filters passed ad-hoc as varargs.
 */
public interface VisitorFilterFactory {
	VisitorFilter newVisitorFilter();
}
