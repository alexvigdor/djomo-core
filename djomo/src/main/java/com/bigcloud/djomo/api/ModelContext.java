/*******************************************************************************
 * Copyright 2022 Alex Vigdor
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

import java.lang.reflect.Type;

import com.bigcloud.djomo.Models;

/**
 * Resolves and registers {@link Model} instances by java type. Serves as the
 * context passed to Model constructors while models are being constructed, and
 * provides access to the owning {@link com.bigcloud.djomo.Models} registry.
 */
public interface ModelContext {
	<T> Model<T> get(Type type);

	void set(Type type, Model<?> model);

	Models models();
}
