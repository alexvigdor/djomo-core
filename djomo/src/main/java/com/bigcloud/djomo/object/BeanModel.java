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
package com.bigcloud.djomo.object;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.AbstractMap;
import java.util.Map;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.bigcloud.djomo.api.Field;
import com.bigcloud.djomo.api.ModelContext;

/**
 * An {@link com.bigcloud.djomo.api.ObjectModel} for JavaBean-style classes,
 * discovering fields from public getter and setter methods and honoring
 * {@link com.bigcloud.djomo.annotation.Property} and
 * {@link com.bigcloud.djomo.annotation.Ignore} annotations.
 */
public class BeanModel<T> extends ObjectMethodsModel<T> {
	private final MethodHandle constructor;

	public BeanModel(Type type, ModelContext context, MethodHandle constructor) throws IllegalAccessException {
		super(type, context);
		this.constructor = constructor == null ? null : constructor.asType(MethodType.methodType(Object.class));
	}

	@Override
	public Object maker() {
		try {
			return constructor.invokeExact();
		} catch (Throwable e) {
			throw new RuntimeException("Unable to create instance of " + type.getName(), e);
		}
	}

	@Override
	protected Map<CharSequence, Field> initFields(ModelContext context) throws IllegalAccessException {
		MethodHandles.Lookup lookup = MethodHandles.lookup();
		var fields = new ConcurrentHashMap<String, BeanField.Builder>();
		Function<String, BeanField.Builder> fieldLookup = (name) -> fields.computeIfAbsent(name,
				n -> BeanField.builder().name(n));
		// start with direct field access; method access will override
		for (var field : type.getFields()) {
			if (!Modifier.isStatic(field.getModifiers()) && field.trySetAccessible()) {
				publicField(lookup, context, getFieldBuilder(fieldLookup, field, field.getName()), field, typeArgs);
			}
		}
		processMethods(lookup, context, fieldLookup);
		return fields.entrySet().stream()
				.map(e -> new AbstractMap.SimpleEntry<String, Field>(e.getKey(), e.getValue().build()))
				.collect(Collectors.toMap(Entry::getKey, Entry::getValue));
	}

	@Override
	protected void processMethod(Method method, MethodHandles.Lookup lookup, ModelContext context,
			Function<String, BeanField.Builder> fieldLookup) throws IllegalAccessException {
		String name = method.getName();
		if (!Modifier.isStatic(method.getModifiers()) && name.startsWith("set") && name.length() > 3
				&& method.getParameterCount() == 1 && method.trySetAccessible()) {
			name = name.substring(3, 4).toLowerCase().concat(name.substring(4));
			mutator(lookup, context, getFieldBuilder(fieldLookup, method, name), method, typeArgs);
		}
	}

	@Override
	public T make(Object maker) {
		return (T) maker;
	}
}
