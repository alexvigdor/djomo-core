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
 * Reads a field value from a target object using method handles or reflection,
 * with type-specialized variants avoiding boxing for primitive fields.
 */
public interface FieldAccessor<T> {
	T get(Object target);

	@FunctionalInterface
	interface Obj<T> extends FieldAccessor<T> {
		@Override
		T get(Object target);
	}

	@FunctionalInterface
	interface Int extends FieldAccessor<Integer> {
		int getInt(Object target);

		@Override
		default Integer get(Object target) {
			return getInt(target);
		}
	}

	@FunctionalInterface
	interface Long extends FieldAccessor<java.lang.Long> {
		long getLong(Object target);

		@Override
		default java.lang.Long get(Object target) {
			return getLong(target);
		}
	}

	@FunctionalInterface
	interface Double extends FieldAccessor<java.lang.Double> {
		double getDouble(Object target);

		@Override
		default java.lang.Double get(Object target) {
			return getDouble(target);
		}
	}

	@FunctionalInterface
	interface Float extends FieldAccessor<java.lang.Float> {
		float getFloat(Object target);

		@Override
		default java.lang.Float get(Object target) {
			return getFloat(target);
		}
	}

	@FunctionalInterface
	interface Boolean extends FieldAccessor<java.lang.Boolean> {
		boolean getBoolean(Object target);

		@Override
		default java.lang.Boolean get(Object target) {
			return getBoolean(target);
		}
	}

	static FieldAccessor<?> ofMethod(MethodHandles.Lookup lookup, Method method, Class<?> targetType) throws Throwable {
		MethodHandle mh = lookup.unreflect(method);
		try {
			MethodHandles.Lookup targetLookup = LookupUtil.privateLookup(lookup, method.getDeclaringClass());
			if (targetType == int.class) {
				return createLambda(targetLookup, Int.class, "getInt", MethodType.methodType(int.class, Object.class),
						mh);
			} else if (targetType == long.class) {
				return createLambda(targetLookup, Long.class, "getLong",
						MethodType.methodType(long.class, Object.class), mh);
			} else if (targetType == double.class) {
				return createLambda(targetLookup, Double.class, "getDouble",
						MethodType.methodType(double.class, Object.class), mh);
			} else if (targetType == float.class) {
				return createLambda(targetLookup, Float.class, "getFloat",
						MethodType.methodType(float.class, Object.class), mh);
			} else if (targetType == boolean.class) {
				return createLambda(targetLookup, Boolean.class, "getBoolean",
						MethodType.methodType(boolean.class, Object.class), mh);
			} else {
				return createLambda(targetLookup, Obj.class, "get", MethodType.methodType(Object.class, Object.class),
						mh);
			}
		} catch (IllegalAccessException | LambdaConversionException e) {
			return ofMethodHandle(mh, targetType);
		}
	}

	static FieldAccessor<?> ofMethodHandle(MethodHandle mh, Class<?> targetType) {
		if (targetType == int.class) {
			MethodHandle adapted = mh.asType(MethodType.methodType(int.class, Object.class));
			return (Int) t -> {
				try {
					return (int) adapted.invokeExact(t);
				} catch (Throwable e) {
					sneakyThrow(e);
					return 0;
				}
			};
		} else if (targetType == long.class) {
			MethodHandle adapted = mh.asType(MethodType.methodType(long.class, Object.class));
			return (Long) t -> {
				try {
					return (long) adapted.invokeExact(t);
				} catch (Throwable e) {
					sneakyThrow(e);
					return 0L;
				}
			};
		} else if (targetType == double.class) {
			MethodHandle adapted = mh.asType(MethodType.methodType(double.class, Object.class));
			return (Double) t -> {
				try {
					return (double) adapted.invokeExact(t);
				} catch (Throwable e) {
					sneakyThrow(e);
					return 0.0;
				}
			};
		} else if (targetType == float.class) {
			MethodHandle adapted = mh.asType(MethodType.methodType(float.class, Object.class));
			return (Float) t -> {
				try {
					return (float) adapted.invokeExact(t);
				} catch (Throwable e) {
					sneakyThrow(e);
					return 0.0f;
				}
			};
		} else if (targetType == boolean.class) {
			MethodHandle adapted = mh.asType(MethodType.methodType(boolean.class, Object.class));
			return (Boolean) t -> {
				try {
					return (boolean) adapted.invokeExact(t);
				} catch (Throwable e) {
					sneakyThrow(e);
					return false;
				}
			};
		} else {
			MethodHandle adapted = mh.asType(MethodType.methodType(Object.class, Object.class));
			return (Obj<Object>) t -> {
				try {
					return adapted.invokeExact(t);
				} catch (Throwable e) {
					sneakyThrow(e);
					return null;
				}
			};
		}
	}

	static FieldAccessor<?> ofField(MethodHandles.Lookup lookup, Field field, Class<?> targetType)
			throws IllegalAccessException {
		try {
			Module callerModule = FieldAccessor.class.getModule();
			Module targetModule = targetType.getModule();
			if (callerModule.isNamed() && callerModule != targetModule) {
				callerModule.addReads(targetModule);
			}
			MethodHandles.Lookup targetLookup = MethodHandles.privateLookupIn(field.getDeclaringClass(), lookup);
			VarHandle vh = targetLookup.unreflectVarHandle(field);
			if (targetType == int.class) {
				return (Int) o -> (int) vh.get(o);
			} else if (targetType == long.class) {
				return (Long) o -> (long) vh.get(o);
			} else if (targetType == double.class) {
				return (Double) o -> (double) vh.get(o);
			} else if (targetType == float.class) {
				return (Float) o -> (float) vh.get(o);
			} else if (targetType == boolean.class) {
				return (Boolean) o -> (boolean) vh.get(o);
			} else {
				return (Obj<Object>) vh::get;
			}
		} catch (IllegalAccessException e) {
			return ofMethodHandle(lookup.unreflectGetter(field), targetType);
		}
	}

	@SuppressWarnings("unchecked")
	private static <T> T createLambda(MethodHandles.Lookup lookup, Class<T> interfaceType,
			String methodName, MethodType samType, MethodHandle target) throws Throwable {
		CallSite site = LambdaMetafactory.metafactory(
				lookup,
				methodName,
				MethodType.methodType(interfaceType),
				samType,
				target,
				target.type());
		return (T) site.getTarget().invoke();
	}

	@SuppressWarnings("unchecked")
	private static <E extends Throwable> void sneakyThrow(Throwable e) throws E {
		throw (E) e;
	}
}