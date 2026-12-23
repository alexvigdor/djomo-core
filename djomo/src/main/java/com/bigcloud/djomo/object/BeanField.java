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

import java.lang.annotation.Annotation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.bigcloud.djomo.Resolver;
import com.bigcloud.djomo.api.Field;
import com.bigcloud.djomo.api.ListModel;
import com.bigcloud.djomo.api.Model;
import com.bigcloud.djomo.api.ObjectModel;
import com.bigcloud.djomo.api.Parser;
import com.bigcloud.djomo.api.TemporalType;
import com.bigcloud.djomo.api.Visitor;
import com.bigcloud.djomo.error.AnnotationException;
import com.bigcloud.djomo.error.GetFieldException;
import com.bigcloud.djomo.error.SetFieldException;
import com.bigcloud.djomo.filter.FilterField;
import com.bigcloud.djomo.json.SafeString;
import com.bigcloud.djomo.poly.ResolverModel;

/**
 * A {@link com.bigcloud.djomo.api.Field} implementation backed by JavaBean-style
 * getter and setter methods on the target object.
 */
public class BeanField implements Field, Cloneable {
	protected final FieldAccessor<?> accessor;
	protected final FieldMutator<?> mutator;
	protected final String name;
	/**
	 * The logical property name, as declared. This is what parsers pass to
	 * {@link com.bigcloud.djomo.api.ObjectModel#getField(CharSequence)} and what
	 * models use for field lookup and ordering.
	 */
	protected final Object key;
	/**
	 * The writer-facing representation of {@link #key}: the JSON-escaped form of
	 * the logical name, pre-escaped via {@link SafeString} so the optimized JSON
	 * writer can emit it without further escaping. Used only when visiting fields;
	 * never used for lookup.
	 */
	protected final Object wkey;
	protected final Model model;
	protected final Annotation[] annotations;

	/**
	 * Returns the pre-escaped writer representation of a logical property name:
	 * the JSON-escaped form when the name is a reasonably short string, the name
	 * itself otherwise.
	 */
	private static Object writerKeyFor(Object key) {
		return key instanceof String cs && cs.length() < 1000 ? SafeString.safeStringFor(cs) : key;
	}

	public BeanField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Model model,
			Annotation... annotations) {
		this.accessor = accessor;
		this.mutator = mutator == null ? FieldMutator.noopFor(model.getType()) : mutator;
		this.name = name;
		this.key = name;
		this.wkey = writerKeyFor(name);
		this.model = model;
		this.annotations = annotations;
	}

	BeanField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Object key, Model model,
			Annotation... annotations) {
		this.accessor = accessor;
		this.mutator = mutator == null ? FieldMutator.noopFor(model.getType()) : mutator;
		this.name = name;
		this.key = key;
		this.wkey = writerKeyFor(key);
		this.model = model;
		this.annotations = annotations;
	}

	protected BeanField(String name, Model model, Annotation... annotations) {
		this.accessor = null;
		this.mutator = FieldMutator.noopFor(model.getType());
		this.name = name;
		this.key = name;
		this.wkey = writerKeyFor(name);
		this.model = model;
		this.annotations = annotations;
	}

	protected BeanField(String name, Object key, Model model, Annotation... annotations) {
		this.accessor = null;
		this.mutator = FieldMutator.noopFor(model.getType());
		this.name = name;
		this.key = key;
		this.wkey = writerKeyFor(key);
		this.model = model;
		this.annotations = annotations;
	}

	@Override
	public Object key() {
		return key;
	}

	@Override
	@SuppressWarnings("unchecked")
	public <T extends Annotation> T getAnnotation(Class<T> annotationClass) {
		for (Annotation a : annotations) {
			if (annotationClass.isInstance(a)) {
				return (T) a;
			}
		}
		return null;
	}

	@Override
	public Model model() {
		return model;
	}

	@Override
	public Object get(Object o) {
		try {
			return accessor.get(o);
		} catch (Throwable e) {
			throw createGetException(o, e);
		}
	}

	protected GetFieldException createGetException(Object o, Throwable e) {
		return new GetFieldException("Error accessing " + name + " for " + o + " (" + o.getClass().getName() + ")", e);
	}

	@Override
	@SuppressWarnings("unchecked")
	public void set(Object receiver, Object value) {
		try {
			((FieldMutator<Object>) mutator).set(receiver, value);
		} catch (Throwable e) {
			throw createSetException(receiver, value, e);
		}
	}

	protected SetFieldException createSetException(Object receiver, Object value, Throwable e) {
		return new SetFieldException(
				"Error setting " + name + " = " + value + " for " + receiver + " (" + receiver.getClass().getName()
						+ ")",
				e);
	}

	@Override
	public void visit(Object source, Visitor visitor) {
		Object val;
		try {
			val = accessor.get(source);
		} catch (Throwable e) {
			throw createGetException(source, e);
		}
		visitor.visitObjectField(wkey);
		model.tryVisit(val, visitor);
	}

	@Override
	@SuppressWarnings("unchecked")
	public void parse(Object dest, Parser parser) {
		var value = parser.parse(model);
		try {
			((FieldMutator<Object>) mutator).set(dest, value);
		} catch (Throwable e) {
			throw createSetException(dest, value, e);
		}
	}

	@Override
	public Field rekey(Object newKey) {
		return new BeanField(accessor, mutator, name, newKey, model, annotations);
	}

	public static Builder builder() {
		return new Builder();
	}

	public static class StringField extends BeanField {
		private final FieldAccessor.Obj<String> strAccessor;
		private final FieldMutator.Obj<String> strMutator;

		@SuppressWarnings("unchecked")
		public StringField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Model model,
				Annotation... annotations) {
			super(accessor, mutator, name, model, annotations);
			this.strAccessor = (FieldAccessor.Obj<String>) this.accessor;
			this.strMutator = (FieldMutator.Obj<String>) this.mutator;
		}

		@SuppressWarnings("unchecked")
		StringField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Object key, Model model,
				Annotation... annotations) {
			super(accessor, mutator, name, key, model, annotations);
			this.strAccessor = (FieldAccessor.Obj<String>) this.accessor;
			this.strMutator = (FieldMutator.Obj<String>) this.mutator;
		}

		@Override
		public void parse(Object dest, Parser parser) {
			CharSequence value = parser.parseString();
			try {
				strMutator.set(dest, value != null ? value.toString() : null);
			} catch (Throwable e) {
				throw createSetException(dest, value, e);
			}
		}

		@Override
		public void visit(Object source, Visitor visitor) {
			String val;
			try {
				val = strAccessor.get(source);
			} catch (Throwable e) {
				throw createGetException(source, e);
			}
			visitor.visitObjectField(wkey);
			if (val == null) {
				visitor.visitNull();
			} else {
				visitor.visitString(val);
			}
		}

		@Override
		public Field rekey(Object newKey) {
			return new StringField(accessor, mutator, name, newKey, model, annotations);
		}
	}

	public static class TemporalField extends BeanField {
		private final FieldAccessor.Obj<TemporalAccessor> tempAccessor;
		private final FieldMutator.Obj<TemporalAccessor> tempMutator;
		private final TemporalType<?> temporalType;

		@SuppressWarnings("unchecked")
		public TemporalField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Model model,
				Annotation... annotations) {
			super(accessor, mutator, name, model, annotations);
			this.tempAccessor = (FieldAccessor.Obj<TemporalAccessor>) this.accessor;
			this.tempMutator = (FieldMutator.Obj<TemporalAccessor>) this.mutator;
			this.temporalType = TemporalType.typeOf(model.getType());
		}

		@SuppressWarnings("unchecked")
		TemporalField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Object key, Model model,
				Annotation... annotations) {
			super(accessor, mutator, name, key, model, annotations);
			this.tempAccessor = (FieldAccessor.Obj<TemporalAccessor>) this.accessor;
			this.tempMutator = (FieldMutator.Obj<TemporalAccessor>) this.mutator;
			this.temporalType = TemporalType.typeOf(model.getType());
		}

		@Override
		public void parse(Object dest, Parser parser) {
			TemporalAccessor value = parser.parseTemporal(temporalType);
			try {
				tempMutator.set(dest, value);
			} catch (Throwable e) {
				throw createSetException(dest, value, e);
			}
		}

		@Override
		public void visit(Object source, Visitor visitor) {
			TemporalAccessor val;
			try {
				val = tempAccessor.get(source);
			} catch (Throwable e) {
				throw createGetException(source, e);
			}
			visitor.visitObjectField(wkey);
			if (val == null) {
				visitor.visitNull();
			} else {
				visitor.visitTemporal(val);
			}
		}

		@Override
		public Field rekey(Object newKey) {
			return new TemporalField(accessor, mutator, name, newKey, model, annotations);
		}
	}

	public static class UUIDField extends BeanField {
		private final FieldAccessor.Obj<UUID> uuidAccessor;
		private final FieldMutator.Obj<UUID> uuidMutator;

		@SuppressWarnings("unchecked")
		public UUIDField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Model model,
				Annotation... annotations) {
			super(accessor, mutator, name, model, annotations);
			this.uuidAccessor = (FieldAccessor.Obj<UUID>) this.accessor;
			this.uuidMutator = (FieldMutator.Obj<UUID>) this.mutator;
		}

		@SuppressWarnings("unchecked")
		UUIDField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Object key, Model model,
				Annotation... annotations) {
			super(accessor, mutator, name, key, model, annotations);
			this.uuidAccessor = (FieldAccessor.Obj<UUID>) this.accessor;
			this.uuidMutator = (FieldMutator.Obj<UUID>) this.mutator;
		}

		@Override
		public void parse(Object dest, Parser parser) {
			UUID value = parser.parseUUID();
			try {
				uuidMutator.set(dest, value);
			} catch (Throwable e) {
				throw createSetException(dest, value, e);
			}
		}

		@Override
		public void visit(Object source, Visitor visitor) {
			UUID val;
			try {
				val = uuidAccessor.get(source);
			} catch (Throwable e) {
				throw createGetException(source, e);
			}
			visitor.visitObjectField(wkey);
			if (val == null) {
				visitor.visitNull();
			} else {
				visitor.visitUUID(val);
			}
		}

		@Override
		public Field rekey(Object newKey) {
			return new UUIDField(accessor, mutator, name, newKey, model, annotations);
		}
	}

	public static class DoubleField extends BeanField {
		private final FieldAccessor.Double doubleAccessor;
		private final FieldMutator.Double doubleMutator;

		public DoubleField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Model model,
				Annotation... annotations) {
			super(accessor, mutator, name, model, annotations);
			this.doubleAccessor = (FieldAccessor.Double) this.accessor;
			this.doubleMutator = (FieldMutator.Double) this.mutator;
		}

		DoubleField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Object key, Model model,
				Annotation... annotations) {
			super(accessor, mutator, name, key, model, annotations);
			this.doubleAccessor = (FieldAccessor.Double) this.accessor;
			this.doubleMutator = (FieldMutator.Double) this.mutator;
		}

		@Override
		public void parse(Object dest, Parser parser) {
			double value = parser.parseDouble();
			try {
				doubleMutator.setDouble(dest, value);
			} catch (Throwable e) {
				throw createSetException(dest, value, e);
			}
		}

		@Override
		public void visit(Object source, Visitor visitor) {
			double val;
			try {
				val = doubleAccessor.getDouble(source);
			} catch (Throwable e) {
				throw createGetException(source, e);
			}
			visitor.visitObjectField(wkey);
			visitor.visitDouble(val);
		}

		@Override
		public Field rekey(Object newKey) {
			return new DoubleField(accessor, mutator, name, newKey, model, annotations);
		}
	}

	public static class FloatField extends BeanField {
		private final FieldAccessor.Float floatAccessor;
		private final FieldMutator.Float floatMutator;

		public FloatField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Model model,
				Annotation... annotations) {
			super(accessor, mutator, name, model, annotations);
			this.floatAccessor = (FieldAccessor.Float) this.accessor;
			this.floatMutator = (FieldMutator.Float) this.mutator;
		}

		FloatField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Object key, Model model,
				Annotation... annotations) {
			super(accessor, mutator, name, key, model, annotations);
			this.floatAccessor = (FieldAccessor.Float) this.accessor;
			this.floatMutator = (FieldMutator.Float) this.mutator;
		}

		@Override
		public void parse(Object dest, Parser parser) {
			float value = parser.parseFloat();
			try {
				floatMutator.setFloat(dest, value);
			} catch (Throwable e) {
				throw createSetException(dest, value, e);
			}
		}

		@Override
		public void visit(Object source, Visitor visitor) {
			float val;
			try {
				val = floatAccessor.getFloat(source);
			} catch (Throwable e) {
				throw createGetException(source, e);
			}
			visitor.visitObjectField(wkey);
			visitor.visitFloat(val);
		}

		@Override
		public Field rekey(Object newKey) {
			return new FloatField(accessor, mutator, name, newKey, model, annotations);
		}
	}

	public static class LongField extends BeanField {
		private final FieldAccessor.Long longAccessor;
		private final FieldMutator.Long longMutator;

		public LongField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Model model,
				Annotation... annotations) {
			super(accessor, mutator, name, model, annotations);
			this.longAccessor = (FieldAccessor.Long) this.accessor;
			this.longMutator = (FieldMutator.Long) this.mutator;
		}

		LongField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Object key, Model model,
				Annotation... annotations) {
			super(accessor, mutator, name, key, model, annotations);
			this.longAccessor = (FieldAccessor.Long) this.accessor;
			this.longMutator = (FieldMutator.Long) this.mutator;
		}

		@Override
		public void parse(Object dest, Parser parser) {
			long value = parser.parseLong();
			try {
				longMutator.setLong(dest, value);
			} catch (Throwable e) {
				throw createSetException(dest, value, e);
			}
		}

		@Override
		public void visit(Object source, Visitor visitor) {
			long val;
			try {
				val = longAccessor.getLong(source);
			} catch (Throwable e) {
				throw createGetException(source, e);
			}
			visitor.visitObjectField(wkey);
			visitor.visitLong(val);
		}

		@Override
		public Field rekey(Object newKey) {
			return new LongField(accessor, mutator, name, newKey, model, annotations);
		}
	}

	public static class IntField extends BeanField {
		private final FieldAccessor.Int intAccessor;
		private final FieldMutator.Int intMutator;

		public IntField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Model model,
				Annotation... annotations) {
			super(accessor, mutator, name, model, annotations);
			this.intAccessor = (FieldAccessor.Int) this.accessor;
			this.intMutator = (FieldMutator.Int) this.mutator;
		}

		IntField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Object key, Model model,
				Annotation... annotations) {
			super(accessor, mutator, name, key, model, annotations);
			this.intAccessor = (FieldAccessor.Int) this.accessor;
			this.intMutator = (FieldMutator.Int) this.mutator;
		}

		@Override
		public void parse(Object dest, Parser parser) {
			int value = parser.parseInt();
			try {
				intMutator.setInt(dest, value);
			} catch (Throwable e) {
				throw createSetException(dest, value, e);
			}
		}

		@Override
		public void visit(Object source, Visitor visitor) {
			int val;
			try {
				val = intAccessor.getInt(source);
			} catch (Throwable e) {
				throw createGetException(source, e);
			}
			visitor.visitObjectField(wkey);
			visitor.visitInt(val);
		}

		@Override
		public Field rekey(Object newKey) {
			return new IntField(accessor, mutator, name, newKey, model, annotations);
		}
	}

	public static class BooleanField extends BeanField {
		private final FieldAccessor.Boolean boolAccessor;
		private final FieldMutator.Boolean boolMutator;

		public BooleanField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Model model,
				Annotation... annotations) {
			super(accessor, mutator, name, model, annotations);
			this.boolAccessor = (FieldAccessor.Boolean) this.accessor;
			this.boolMutator = (FieldMutator.Boolean) this.mutator;
		}

		BooleanField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Object key, Model model,
				Annotation... annotations) {
			super(accessor, mutator, name, key, model, annotations);
			this.boolAccessor = (FieldAccessor.Boolean) this.accessor;
			this.boolMutator = (FieldMutator.Boolean) this.mutator;
		}

		@Override
		public void parse(Object dest, Parser parser) {
			boolean value = parser.parseBoolean();
			try {
				boolMutator.setBoolean(dest, value);
			} catch (Throwable e) {
				throw createSetException(dest, value, e);
			}
		}

		@Override
		public void visit(Object source, Visitor visitor) {
			boolean val;
			try {
				val = boolAccessor.getBoolean(source);
			} catch (Throwable e) {
				throw createGetException(source, e);
			}
			visitor.visitObjectField(wkey);
			visitor.visitBoolean(val);
		}

		@Override
		public Field rekey(Object newKey) {
			return new BooleanField(accessor, mutator, name, newKey, model, annotations);
		}
	}

	public static class ObjectField extends BeanField {
		protected final ObjectModel<?> objectModel;
		private final FieldMutator.Obj<Object> objMutator;

		@SuppressWarnings("unchecked")
		public ObjectField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, ObjectModel<?> model,
				Annotation... annotations) {
			super(accessor, mutator, name, model, annotations);
			this.objectModel = model;
			this.objMutator = (FieldMutator.Obj<Object>) this.mutator;
		}

		@SuppressWarnings("unchecked")
		ObjectField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Object key, ObjectModel<?> model,
				Annotation... annotations) {
			super(accessor, mutator, name, key, model, annotations);
			this.objectModel = model;
			this.objMutator = (FieldMutator.Obj<Object>) this.mutator;
		}

		@Override
		public void parse(Object dest, Parser parser) {
			var value = parser.parseObject(objectModel);
			try {
				objMutator.set(dest, value);
			} catch (Throwable e) {
				throw createSetException(dest, value, e);
			}
		}

		@Override
		public Field rekey(Object newKey) {
			return new ObjectField(accessor, mutator, name, newKey, objectModel, annotations);
		}
	}

	public static class ListField extends BeanField {
		protected final ListModel<?> listModel;
		private final FieldMutator.Obj<Object> listMutator;

		@SuppressWarnings("unchecked")
		public ListField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, ListModel<?> model,
				Annotation... annotations) {
			super(accessor, mutator, name, model, annotations);
			this.listModel = model;
			this.listMutator = (FieldMutator.Obj<Object>) this.mutator;
		}

		@SuppressWarnings("unchecked")
		ListField(FieldAccessor<?> accessor, FieldMutator<?> mutator, String name, Object key, ListModel<?> model,
				Annotation... annotations) {
			super(accessor, mutator, name, key, model, annotations);
			this.listModel = model;
			this.listMutator = (FieldMutator.Obj<Object>) this.mutator;
		}

		@Override
		public void parse(Object dest, Parser parser) {
			var value = parser.parseList(listModel);
			try {
				listMutator.set(dest, value);
			} catch (Throwable e) {
				throw createSetException(dest, value, e);
			}
		}

		@Override
		public Field rekey(Object newKey) {
			return new ListField(accessor, mutator, name, newKey, listModel, annotations);
		}
	}

	public static class Builder {
		private FieldAccessor<?> accessor;
		private FieldMutator<?> mutator;

		// Deferred targets compiled in build() once model.getType() is known
		private MethodHandles.Lookup accessorLookup;
		private Method accessorMethod;
		private java.lang.reflect.Field accessorField;

		private MethodHandles.Lookup mutatorLookup;
		private Method mutatorMethod;
		private java.lang.reflect.Field mutatorField;
		private MethodHandle mutatorHandle;

		private String name;
		private final List<Annotation> annotations = new ArrayList<>();
		private Model model;

		public Field build() {
			var annotationArray = annotations.toArray(Annotation[]::new);

			if (model instanceof ResolverModel rm && rm.getResolver() instanceof Resolver.Substitute rs
					&& rs.getSubstitute() != null) {
				model = rs.getSubstitute();
			}

			// Try JDK 24+ Class-File bytecode generation when no custom MethodHandle/lambda
			// is supplied
			if (accessor == null && mutator == null && mutatorHandle == null
					&& (accessorMethod != null || accessorField != null)) {
				MethodHandles.Lookup genLookup = accessorLookup != null ? accessorLookup : mutatorLookup;
				Class<?> sourceClass = accessorMethod != null ? accessorMethod.getDeclaringClass()
						: accessorField.getDeclaringClass();
				Class<?> destClass = mutatorMethod != null ? mutatorMethod.getDeclaringClass()
						: mutatorField != null ? mutatorField.getDeclaringClass() : sourceClass;

				BeanField generated = FieldGenerator.tryGenerate(
						genLookup, sourceClass, destClass, accessorMethod, accessorField, mutatorMethod,
						name, model, annotationArray);
				if (generated != null) {
					return generated;
				}
			}
			Class<?> type = model.getType();

			FieldAccessor<?> resolvedAccessor = resolveAccessor(type);
			FieldMutator<?> resolvedMutator = resolveMutator(type);

			Field field;
			if (type == String.class) {
				field = new StringField(resolvedAccessor, resolvedMutator, name, model, annotationArray);
			} else if (type == double.class) {
				field = new DoubleField(resolvedAccessor, resolvedMutator, name, model, annotationArray);
			} else if (type == float.class) {
				field = new FloatField(resolvedAccessor, resolvedMutator, name, model, annotationArray);
			} else if (type == int.class) {
				field = new IntField(resolvedAccessor, resolvedMutator, name, model, annotationArray);
			} else if (type == long.class) {
				field = new LongField(resolvedAccessor, resolvedMutator, name, model, annotationArray);
			} else if (type == boolean.class) {
				field = new BooleanField(resolvedAccessor, resolvedMutator, name, model, annotationArray);
			} else if (TemporalAccessor.class.isAssignableFrom(type)) {
				field = new TemporalField(resolvedAccessor, resolvedMutator, name, model, annotationArray);
			} else if (UUID.class.isAssignableFrom(type)) {
				field = new UUIDField(resolvedAccessor, resolvedMutator, name, model, annotationArray);
			} else {
				if (model instanceof ResolverModel rm && rm.getResolver() instanceof Resolver.Substitute rs
						&& rs.getSubstitute() != null) {
					model = rs.getSubstitute();
				}
				if (model instanceof ObjectModel om) {
					field = new ObjectField(resolvedAccessor, resolvedMutator, name, om, annotationArray);
				} else if (model instanceof ListModel lm) {
					field = new ListField(resolvedAccessor, resolvedMutator, name, lm, annotationArray);
				} else {
					field = new BeanField(resolvedAccessor, resolvedMutator, name, model, annotationArray);
				}
			}

			if (resolvedAccessor == null) {
				field = new WriteOnlyField(field);
			}
			return field;
		}

		private FieldAccessor<?> resolveAccessor(Class<?> type) {
			if (accessor != null)
				return accessor;
			try {
				if (accessorMethod != null) {
					return FieldAccessor.ofMethod(accessorLookup, accessorMethod, type);
				}
				if (accessorField != null) {
					return FieldAccessor.ofField(accessorLookup, accessorField, type);
				}
			} catch (Throwable e) {
				throw new RuntimeException("Failed to create accessor for field " + name, e);
			}
			return null;
		}

		private FieldMutator<?> resolveMutator(Class<?> type) {
			if (mutator != null)
				return mutator;
			try {
				if (mutatorMethod != null) {
					return FieldMutator.ofMethod(mutatorLookup, mutatorMethod, type);
				}
				if (mutatorField != null) {
					return FieldMutator.ofField(mutatorLookup, mutatorField, type);
				}
				if (mutatorHandle != null) {
					return FieldMutator.ofMethodHandle(mutatorHandle, type);
				}
			} catch (Throwable e) {
				throw new RuntimeException("Failed to create mutator for field " + name, e);
			}
			return null;
		}

		public Builder accessor(FieldAccessor<?> accessor) {
			this.accessor = accessor;
			return this;
		}

		public Builder accessor(MethodHandles.Lookup lookup, Method method) {
			this.accessorLookup = lookup;
			this.accessorMethod = method;
			return this;
		}

		public Builder accessor(MethodHandles.Lookup lookup, java.lang.reflect.Field field) {
			this.accessorLookup = lookup;
			this.accessorField = field;
			return this;
		}

		public Builder mutator(FieldMutator<?> mutator) {
			this.mutator = mutator;
			return this;
		}

		public Builder mutator(MethodHandles.Lookup lookup, Method method) {
			this.mutatorLookup = lookup;
			this.mutatorMethod = method;
			return this;
		}

		public Builder mutator(MethodHandles.Lookup lookup, java.lang.reflect.Field field) {
			this.mutatorLookup = lookup;
			this.mutatorField = field;
			return this;
		}

		public Builder mutator(MethodHandle mutator) {
			this.mutatorHandle = mutator;
			return this;
		}

		public Builder model(Model model) {
			this.model = model;
			return this;
		}

		public Builder name(String name) {
			this.name = name;
			return this;
		}

		public Builder annotation(Annotation annotation) {
			for (Annotation a : annotations) {
				if (a.getClass().equals(annotation.getClass()) && !a.equals(annotation)) {
					throw new AnnotationException(
							"Field " + name + " has two non-matching Annotations declared: " + a + " and "
									+ annotations);
				}
			}
			annotations.add(annotation);
			return this;
		}
	}

	/**
	 * The write-only field wrapper: a mutator-only field has no accessor, so
	 * the write path cannot read a value back. get() returns null and visit()
	 * emits nothing - not even the field's key. A named class (rather than an
	 * anonymous one) so {@link ObjectModelGenerator} can recognize write-only
	 * fields positionally when collapsing visitFields.
	 */
	static final class WriteOnlyField extends FilterField {
		WriteOnlyField(Field field) {
			super(field);
		}

		@Override
		public Object get(Object o) {
			return null;
		}

		@Override
		public void visit(Object source, Visitor visitor) {
		}
	}
}