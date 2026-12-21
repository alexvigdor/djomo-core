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
package com.bigcloud.djomo.filter;

import java.lang.annotation.Annotation;

import com.bigcloud.djomo.api.Field;
import com.bigcloud.djomo.api.Model;
import com.bigcloud.djomo.api.Parser;
import com.bigcloud.djomo.api.Visitor;

/**
 * Base {@link com.bigcloud.djomo.api.Field} for wrapping and filtering another
 * field, delegating all operations to the wrapped field by default; subclasses
 * override just the operations of interest.
 */
public abstract class FilterField implements Field, Cloneable {
	protected Field field;

	public FilterField(Field field) {
		this.field = field;
	}

	@Override
	public Object key() {
		return field.key();
	}

	@Override
	public <T extends Annotation> T getAnnotation(Class<T> annotationClass) {
		return field.getAnnotation(annotationClass);
	}

	@Override
	public Model model() {
		return field.model();
	}

	@Override
	public Object get(Object source) {
		return field.get(source);
	}

	@Override
	public void set(Object destination, Object value) {
		field.set(destination, value);
	}

	@Override
	public void visit(Object source, Visitor visitor) {
		field.visit(source, visitor);
	}

	@Override
	public void parse(Object destination, Parser parser) {
		field.parse(destination, parser);
	}

	@Override
	public Field rekey(Object newKey) {
		FilterField cloned = clone();
		cloned.field = field.rekey(newKey);
		return cloned;
	}

	public FilterField clone() {
		try {
			FilterField f = (FilterField) super.clone();
			return f;
		} catch (CloneNotSupportedException e) {
			throw new RuntimeException(e);
		}
	}

}
