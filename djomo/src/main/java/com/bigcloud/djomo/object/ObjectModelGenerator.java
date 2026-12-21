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
package com.bigcloud.djomo.object;

import java.lang.reflect.Type;

import com.bigcloud.djomo.api.ModelContext;
import com.bigcloud.djomo.api.ObjectModel;

/**
 * Generates optimized {@link ObjectModel} implementations for the BeanModel,
 * RecordModel and BuilderModel instances that {@link ObjectModelFactory} would
 * otherwise construct, following the same multi-release jar pattern as
 * {@link FieldGenerator}: this base-source version performs no generation, so
 * the literal models are used as-is. The JDK 24+ version under
 * src/main/java24 replaces this class in the multi-release jar and generates
 * dynamic model subclasses with an optimized {@code getField}, {@code maker}
 * and {@code make} implementation.
 *
 * @author Alex Vigdor
 */
final class ObjectModelGenerator {
	private ObjectModelGenerator() {
	}

	/**
	 * Generates an optimized object model for the given literal model, or returns
	 * {@code null} to fall back to the literal model.
	 *
	 * @param literalModel the BeanModel, RecordModel or BuilderModel instance
	 *                     that {@link ObjectModelFactory} constructed
	 * @param type the type description the literal model was created with
	 * @param context the model context passed to the literal model
	 * @return the generated object model, or {@code null} to use the literal
	 *         model
	 */
	static ObjectModel<?> tryGenerate(ObjectModel<?> literalModel, Type type, ModelContext context) {
		return null;
	}
}