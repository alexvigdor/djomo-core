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

import java.lang.invoke.CallSite;
import java.lang.invoke.LambdaConversionException;
import java.lang.invoke.LambdaMetafactory;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Writes a field value into a target object using method handles or reflection,
 * with type-specialized variants avoiding boxing for primitive fields.
 */
public interface FieldMutator<T> {
	void set(Object target, T value);

	@FunctionalInterface
	interface Obj<T> extends FieldMutator<T> {
		@Override
		void set(Object target, T value);
	}

	@FunctionalInterface
	interface Int extends FieldMutator<Integer> {
		void setInt(Object target, int value);

		@Override
		default void set(Object target, Integer value) {
			setInt(target, value);
		}
	}

	@FunctionalInterface
	interface Long extends FieldMutator<java.lang.Long> {
		void setLong(Object target, long value);

		@Override
		default void set(Object target, java.lang.Long value) {
			setLong(target, value);
		}
	}

	@FunctionalInterface
	interface Double extends FieldMutator<java.lang.Double> {
		void setDouble(Object target, double value);

		@Override
		default void set(Object target, java.lang.Double value) {
			setDouble(target, value);
		}
	}

	@FunctionalInterface
	interface Float extends FieldMutator<java.lang.Float> {
		void setFloat(Object target, float value);

		@Override
		default void set(Object target, java.lang.Float value) {
			setFloat(target, value);
		}
	}

	@FunctionalInterface
	interface Boolean extends FieldMutator<java.lang.Boolean> {
		void setBoolean(Object target, boolean value);

		@Override
		default void set(Object target, java.lang.Boolean value) {
			setBoolean(target, value);
		}
	}

	Obj<Object> NOOP_OBJ = (t, v) -> {
	};
	Int NOOP_INT = (t, v) -> {
	};
	Long NOOP_LONG = (t, v) -> {
	};
	Double NOOP_DOUBLE = (t, v) -> {
	};
	Float NOOP_FLOAT = (t, v) -> {
	};
	Boolean NOOP_BOOLEAN = (t, v) -> {
	};

	static FieldMutator<?> noopFor(Class<?> targetType) {
		if (targetType == int.class)
			return NOOP_INT;
		if (targetType == long.class)
			return NOOP_LONG;
		if (targetType == double.class)
			return NOOP_DOUBLE;
		if (targetType == float.class)
			return NOOP_FLOAT;
		if (targetType == boolean.class)
			return NOOP_BOOLEAN;
		return NOOP_OBJ;
	}

	static FieldMutator<?> ofMethod(MethodHandles.Lookup lookup, Method method, Class<?> targetType) throws Throwable {
		MethodHandle mh = lookup.unreflect(method);
		MethodHandles.Lookup targetLookup = lookup;
		if ((lookup.lookupModes() & MethodHandles.Lookup.PRIVATE) == 0
				|| lookup.lookupClass() != method.getDeclaringClass()) {
			try {
				Module callerModule = FieldMutator.class.getModule();
				Module targetModule = targetType.getModule();
				if (callerModule.isNamed() && callerModule != targetModule) {
					callerModule.addReads(targetModule);
				}
				targetLookup = MethodHandles.privateLookupIn(method.getDeclaringClass(), lookup);
			} catch (IllegalAccessException e) {
				return ofMethodHandle(mh, targetType);
			}
		}

		MethodType instantiatedType = mh.type().returnType() == void.class
				? mh.type()
				: mh.type().changeReturnType(void.class);
		MethodHandle adaptedMh = mh.type().returnType() == void.class
				? mh
				: MethodHandles.explicitCastArguments(mh, instantiatedType);

		try {
			if (targetType == int.class) {
				return createLambda(targetLookup, Int.class, "setInt",
						MethodType.methodType(void.class, Object.class, int.class), adaptedMh, instantiatedType);
			} else if (targetType == long.class) {
				return createLambda(targetLookup, Long.class, "setLong",
						MethodType.methodType(void.class, Object.class, long.class), adaptedMh, instantiatedType);
			} else if (targetType == double.class) {
				return createLambda(targetLookup, Double.class, "setDouble",
						MethodType.methodType(void.class, Object.class, double.class), adaptedMh, instantiatedType);
			} else if (targetType == float.class) {
				return createLambda(targetLookup, Float.class, "setFloat",
						MethodType.methodType(void.class, Object.class, float.class), adaptedMh, instantiatedType);
			} else if (targetType == boolean.class) {
				return createLambda(targetLookup, Boolean.class, "setBoolean",
						MethodType.methodType(void.class, Object.class, boolean.class), adaptedMh, instantiatedType);
			} else {
				return createLambda(targetLookup, Obj.class, "set",
						MethodType.methodType(void.class, Object.class, Object.class), adaptedMh, instantiatedType);
			}
		} catch (LambdaConversionException e) {
			return ofMethodHandle(mh, targetType);
		}
	}

	static FieldMutator<?> ofField(MethodHandles.Lookup lookup, Field field, Class<?> targetType)
			throws IllegalAccessException {
		try {
			MethodHandles.Lookup targetLookup = LookupUtil.privateLookup(lookup, field.getDeclaringClass());
			VarHandle vh = targetLookup.unreflectVarHandle(field);
			if (targetType == int.class) {
				return (Int) vh::set;
			} else if (targetType == long.class) {
				return (Long) vh::set;
			} else if (targetType == double.class) {
				return (Double) vh::set;
			} else if (targetType == float.class) {
				return (Float) vh::set;
			} else if (targetType == boolean.class) {
				return (Boolean) vh::set;
			} else {
				return (Obj<Object>) vh::set;
			}
		} catch (IllegalAccessException e) {
			return ofMethodHandle(lookup.unreflectSetter(field), targetType);
		}
	}

	static FieldMutator<?> ofMethodHandle(MethodHandle mh, Class<?> targetType) {
		if (targetType == int.class) {
			MethodHandle adapted = mh.asType(MethodType.methodType(void.class, Object.class, int.class));
			return (Int) (t, v) -> {
				try {
					adapted.invokeExact(t, v);
				} catch (Throwable e) {
					sneakyThrow(e);
				}
			};
		} else if (targetType == long.class) {
			MethodHandle adapted = mh.asType(MethodType.methodType(void.class, Object.class, long.class));
			return (Long) (t, v) -> {
				try {
					adapted.invokeExact(t, v);
				} catch (Throwable e) {
					sneakyThrow(e);
				}
			};
		} else if (targetType == double.class) {
			MethodHandle adapted = mh.asType(MethodType.methodType(void.class, Object.class, double.class));
			return (Double) (t, v) -> {
				try {
					adapted.invokeExact(t, v);
				} catch (Throwable e) {
					sneakyThrow(e);
				}
			};
		} else if (targetType == float.class) {
			MethodHandle adapted = mh.asType(MethodType.methodType(void.class, Object.class, float.class));
			return (Float) (t, v) -> {
				try {
					adapted.invokeExact(t, v);
				} catch (Throwable e) {
					sneakyThrow(e);
				}
			};
		} else if (targetType == boolean.class) {
			MethodHandle adapted = mh.asType(MethodType.methodType(void.class, Object.class, boolean.class));
			return (Boolean) (t, v) -> {
				try {
					adapted.invokeExact(t, v);
				} catch (Throwable e) {
					sneakyThrow(e);
				}
			};
		} else {
			MethodHandle adapted = mh.asType(MethodType.methodType(void.class, Object.class, Object.class));
			return (Obj<Object>) (t, v) -> {
				try {
					adapted.invokeExact(t, v);
				} catch (Throwable e) {
					sneakyThrow(e);
				}
			};
		}
	}

	@SuppressWarnings("unchecked")
	private static <T> T createLambda(MethodHandles.Lookup lookup, Class<T> interfaceType,
			String methodName, MethodType samType, MethodHandle target, MethodType instantiatedType) throws Throwable {
		CallSite site = LambdaMetafactory.metafactory(
				lookup,
				methodName,
				MethodType.methodType(interfaceType),
				samType,
				target,
				instantiatedType);
		return (T) site.getTarget().invoke();
	}

	@SuppressWarnings("unchecked")
	private static <E extends Throwable> void sneakyThrow(Throwable e) throws E {
		throw (E) e;
	}
}