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
package com.bigcloud.djomo.poly;

import java.lang.reflect.Type;
import java.util.Collections;

import com.bigcloud.djomo.api.ModelContext;
import com.bigcloud.djomo.api.Parser;
import com.bigcloud.djomo.api.Visitor;
import com.bigcloud.djomo.base.BaseModel;

/**
 * A {@link com.bigcloud.djomo.base.BaseModel} for bare {@link Object} values;
 * parses any JSON value as-is and visits values by their concrete runtime type.
 */
public class AnyModel extends BaseModel<Object>{

	public AnyModel(Type type, ModelContext context) {
		super(type, context);
	}

	@Override
	public Object convert(Object o) {
		return o;
	}

	@Override
	public void visit(Object obj, Visitor visitor) {
		if (obj != null && obj.getClass() == Object.class) {
			// A bare Object instance carries no structure: emit {} for it, the same
			// representation an empty map gets. Re-dispatching the untyped value
			// through the visitor instead would resolve java.lang.Object back to
			// this model and recurse until StackOverflowError. Values with a
			// concrete runtime type still dispatch through the visitor to their
			// own model.
			visitor.visit(Collections.emptyMap(), models.mapModel);
			return;
		}
		visitor.visit(obj);
	}

	@Override
	public Object parse(Parser parser) {
		return parser.parse();
	}

}
