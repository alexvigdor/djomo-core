/*******************************************************************************
 * Copyright 2026 Alex Vigdor
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *    http://apache.org
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *******************************************************************************/
package com.bigcloud.djomo.object;

import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.Label;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.SwitchCase;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.time.temporal.TemporalAccessor;
import java.util.UUID;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

import com.bigcloud.djomo.api.Field;
import com.bigcloud.djomo.api.Model;
import com.bigcloud.djomo.api.ModelContext;
import com.bigcloud.djomo.api.ObjectModel;
import com.bigcloud.djomo.base.BaseObjectModel;
import com.bigcloud.djomo.internal.CharSequenceLookup;

/**
 * JDK 24+ implementation of {@link ObjectModelGenerator}: generates hidden
 * subclasses of BeanModel, RecordModel and BuilderModel with literal knowledge
 * of the field names, field creation and instance construction encoded into
 * the bytecode, using the JEP 416 class-file API.
 *
 * <p>
 * Writing has a fixed field order (parsing cannot count on one), so the
 * generated subclass also collapses {@code visitFields} into a single unrolled
 * method: an ordered series of {@code visitor.visitObjectField(wkey)} calls
 * with the pre-escaped writer keys captured positionally, followed by each
 * field's value visit dispatched by type - a direct typed visitor call for
 * the standard simple models, and the field model's {@code tryVisit} for
 * everything else. The field model remains fully exposed through
 * {@code getField}/{@code fields()} so filters that operate on fields keep
 * working against derivative models.
 *
 * @author Alex Vigdor
 */
final class ObjectModelGenerator {
	private ObjectModelGenerator() {
	}

	/**
	 * Lightweight interface implemented by generated record maker classes so
	 * generated RecordModel subclasses can invoke {@code make()} directly via
	 * {@code invokeinterface} without MethodHandle indirection.
	 */
	@FunctionalInterface
	interface RecordMaker {
		Object make();
	}

	private static final boolean IN_NATIVE_IMAGE = System.getProperty("org.graalvm.nativeimage.imagecode") != null;
	private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();
	/**
	 * The defining loader of this generator class. Generated classes reference
	 * modeled types by binary name, resolved through this loader, so a modeled
	 * type from a different loader is a distinct, incompatible class at runtime
	 * and must never be referenced by name (see {@code doGenerate}).
	 */
	private static final ClassLoader GENERATOR_LOADER = LOOKUP.lookupClass().getClassLoader();

	private static final ClassDesc CD_CHAR_SEQUENCE = ClassDesc.of("java.lang.CharSequence");
	private static final ClassDesc CD_CHAR_ARRAY_SEQUENCE = ClassDesc.of("com.bigcloud.djomo.internal.CharArraySequence");
	private static final ClassDesc CD_CHAR_ARRAY = ClassDesc.ofDescriptor("[C");
	private static final ClassDesc CD_FIELD = ClassDesc.of("com.bigcloud.djomo.api.Field");
	private static final ClassDesc CD_FIELD_ARRAY = CD_FIELD.arrayType();
	private static final ClassDesc CD_BASE_OBJECT_MODEL = ClassDesc.of("com.bigcloud.djomo.base.BaseObjectModel");
	private static final ClassDesc CD_BASE_MODEL = ClassDesc.of("com.bigcloud.djomo.base.BaseModel");
	private static final ClassDesc CD_CLASS = ClassDesc.of("java.lang.Class");
	private static final ClassDesc CD_METHOD_HANDLE = ClassDesc.of("java.lang.invoke.MethodHandle");
	private static final ClassDesc CD_METHOD_HANDLE_ARRAY = CD_METHOD_HANDLE.arrayType();
	private static final ClassDesc CD_RECORD_MODEL = ClassDesc.of("com.bigcloud.djomo.object.RecordModel");
	private static final ClassDesc CD_RECORD_MAKER = ClassDesc.of("com.bigcloud.djomo.object.ObjectModelGenerator$RecordMaker");
	private static final ClassDesc CD_OBJECT_MODEL_GENERATOR = ClassDesc.of("com.bigcloud.djomo.object.ObjectModelGenerator");
	private static final ClassDesc CD_NPE = ClassDesc.of("java.lang.NullPointerException");
	private static final ClassDesc CD_SUPPLIER = ClassDesc.of("java.util.function.Supplier");

	private static final String MAKER_FACTORY_FIELD = "djomoMakerFactory";

	private static final MethodTypeDesc MTD_SUPPLIER_GET = MethodTypeDesc.of(ConstantDescs.CD_Object);
	private static final MethodTypeDesc MTD_GET_FIELD = MethodTypeDesc.of(CD_FIELD, CD_CHAR_SEQUENCE);
	private static final MethodTypeDesc MTD_LENGTH = MethodTypeDesc.of(ConstantDescs.CD_int);
	private static final MethodTypeDesc MTD_CHAR_AT = MethodTypeDesc.of(ConstantDescs.CD_char, ConstantDescs.CD_int);
	private static final MethodTypeDesc MTD_MAKER = MethodTypeDesc.of(ConstantDescs.CD_Object);
	private static final MethodTypeDesc MTD_MAKE = MethodTypeDesc.of(ConstantDescs.CD_Object, ConstantDescs.CD_Object);
	private static final MethodTypeDesc MTD_VOID_INIT = MethodTypeDesc.of(ConstantDescs.CD_void);
	private static final MethodTypeDesc MTD_COMPONENT_SETTER = MethodTypeDesc.of(CD_METHOD_HANDLE, ConstantDescs.CD_int);
	private static final MethodTypeDesc MTD_GET_TYPE = MethodTypeDesc.of(CD_CLASS);
	private static final MethodTypeDesc MTD_COMPONENT_SETTERS = MethodTypeDesc.of(CD_METHOD_HANDLE_ARRAY, CD_CLASS);
	private static final MethodTypeDesc MTD_MAKER_FACTORY = MethodTypeDesc.of(CD_SUPPLIER, CD_CLASS);
	private static final MethodTypeDesc MTD_COLLECT_FIELDS = MethodTypeDesc.of(CD_FIELD_ARRAY, CD_BASE_OBJECT_MODEL);

	private static final ClassDesc CD_VISITOR = ClassDesc.of("com.bigcloud.djomo.api.Visitor");
	private static final ClassDesc CD_MODEL = ClassDesc.of("com.bigcloud.djomo.api.Model");
	private static final ClassDesc CD_OBJECT_ARRAY = ConstantDescs.CD_Object.arrayType();
	private static final ClassDesc CD_UUID = ClassDesc.of("java.util.UUID");
	private static final ClassDesc CD_TEMPORAL_ACCESSOR = ClassDesc.of("java.time.temporal.TemporalAccessor");
	private static final ClassDesc CD_INTEGER = ClassDesc.of("java.lang.Integer");
	private static final ClassDesc CD_LONG = ClassDesc.of("java.lang.Long");
	private static final ClassDesc CD_DOUBLE = ClassDesc.of("java.lang.Double");
	private static final ClassDesc CD_FLOAT = ClassDesc.of("java.lang.Float");
	private static final ClassDesc CD_BOOLEAN = ClassDesc.of("java.lang.Boolean");
	private static final ClassDesc CD_STRING = ClassDesc.of("java.lang.String");

	private static final MethodTypeDesc MTD_WRITE_ORDER_FIELDS = MethodTypeDesc.of(CD_FIELD_ARRAY, CD_BASE_OBJECT_MODEL);
	private static final MethodTypeDesc MTD_WRITER_KEYS = MethodTypeDesc.of(CD_OBJECT_ARRAY, CD_BASE_OBJECT_MODEL);
	private static final MethodTypeDesc MTD_FIELD_GET = MethodTypeDesc.of(ConstantDescs.CD_Object, ConstantDescs.CD_Object);
	private static final MethodTypeDesc MTD_VISIT_FIELDS = MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_Object, CD_VISITOR);
	private static final MethodTypeDesc MTD_VISIT_OBJECT_FIELD = MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_Object);
	private static final MethodTypeDesc MTD_VISIT_INT = MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_int);
	private static final MethodTypeDesc MTD_VISIT_LONG = MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_long);
	private static final MethodTypeDesc MTD_VISIT_DOUBLE = MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_double);
	private static final MethodTypeDesc MTD_VISIT_FLOAT = MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_float);
	private static final MethodTypeDesc MTD_VISIT_BOOLEAN = MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_boolean);
	private static final MethodTypeDesc MTD_VISIT_STRING = MethodTypeDesc.of(ConstantDescs.CD_void, CD_CHAR_SEQUENCE);
	private static final MethodTypeDesc MTD_VISIT_UUID = MethodTypeDesc.of(ConstantDescs.CD_void, CD_UUID);
	private static final MethodTypeDesc MTD_VISIT_TEMPORAL = MethodTypeDesc.of(ConstantDescs.CD_void, CD_TEMPORAL_ACCESSOR);
	private static final MethodTypeDesc MTD_FIELD_MODEL = MethodTypeDesc.of(CD_MODEL);
	private static final MethodTypeDesc MTD_MODEL_TRY_VISIT = MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_Object, CD_VISITOR);
	private static final MethodTypeDesc MTD_INT_VALUE = MethodTypeDesc.of(ConstantDescs.CD_int);
	private static final MethodTypeDesc MTD_LONG_VALUE = MethodTypeDesc.of(ConstantDescs.CD_long);
	private static final MethodTypeDesc MTD_DOUBLE_VALUE = MethodTypeDesc.of(ConstantDescs.CD_double);
	private static final MethodTypeDesc MTD_FLOAT_VALUE = MethodTypeDesc.of(ConstantDescs.CD_float);
	private static final MethodTypeDesc MTD_BOOLEAN_VALUE = MethodTypeDesc.of(ConstantDescs.CD_boolean);

	private static final Map<Class<?>, Class<?>> PRIMITIVE_WRAPPER = Map.of(
			int.class, Integer.class,
			long.class, Long.class,
			double.class, Double.class,
			float.class, Float.class,
			boolean.class, Boolean.class,
			char.class, Character.class,
			byte.class, Byte.class,
			short.class, Short.class);

	private static final String FIELDS_FIELD = "djomoFields";
	/**
	 * The generated model stores each write-ordered field's writer key, value
	 * accessor Field and (for fallback emissions) its value model in dedicated
	 * private final instance fields rather than arrays: the collapsed
	 * visitFields then loads them with getfield instead of array access, which
	 * eliminates the bounds checks and gives the JIT monomorphic field loads -
	 * the same fixed-field design FixedFieldVisitor uses for the literal models.
	 */
	private static String wkeyFieldName(int i) {
		return "djomoWKey" + i;
	}

	private static String writeFieldName(int i) {
		return "djomoWriteField" + i;
	}

	private static String writeModelName(int i) {
		return "djomoWriteModel" + i;
	}
	private static final MethodHandle[] EMPTY_SETTERS = new MethodHandle[0];

	private static final class RecordMakerInfo {
		final java.util.function.Supplier<RecordMaker> makerFactory;
		final MethodHandle[] setters; // (maker, value) -> void

		RecordMakerInfo(java.util.function.Supplier<RecordMaker> makerFactory, MethodHandle[] setters) {
			this.makerFactory = makerFactory;
			this.setters = setters;
		}
	}

	private static final ClassValue<RecordMakerInfo> RECORD_MAKERS = new ClassValue<RecordMakerInfo>() {

		@Override
		protected RecordMakerInfo computeValue(Class<?> type) {
			if (type == null || !type.isRecord() || !Modifier.isPublic(type.getModifiers())) {
				return null;
			}
			MethodHandle constructor;
			try {
				constructor = LOOKUP.unreflectConstructor(type.getDeclaredConstructors()[0]);
			} catch (IllegalAccessException e) {
				return null;
			}
			return generateRecordMaker(type, constructor.type());
		}
	};

	/**
	 * Returns the strongly typed field mutators for a record type, or an empty
	 * array when no typed maker exists for it. Called from generated
	 * {@code componentSetter} overrides during parent constructor execution.
	 */
	static MethodHandle[] componentSetters(Class<?> recordType) {
		RecordMakerInfo info = recordType == null ? null : RECORD_MAKERS.get(recordType);
		return info == null ? EMPTY_SETTERS : info.setters;
	}

	/**
	 * Returns the record maker factory for a record type, or null when no typed
	 * maker exists. Called from generated model constructors to initialize the
	 * final djomoMakerFactory field once per model instance.
	 */
	static java.util.function.Supplier<RecordMaker> makerFactory(Class<?> recordType) {
		RecordMakerInfo info = recordType == null ? null : RECORD_MAKERS.get(recordType);
		return info == null ? null : info.makerFactory;
	}

	/**
	 * Builds the field array in canonical order of the original source keys
	 * (length ascending, lexicographic within each length), matching the
	 * decision-tree indexes baked into the generated getField. Built from the
	 * lookup's read-only snapshot of the source entries: no trie traversal
	 * and no intermediate map.
	 */
	static Field[] collectFields(BaseObjectModel<?> model) {
		Map<CharSequence, Field> entries = model.fieldLookup().originalEntries();
		List<String> names = new ArrayList<>(entries.size());
		for (CharSequence key : entries.keySet()) {
			names.add(key.toString());
		}
		List<String> order = canonicalOrder(names);
		Field[] fields = new Field[order.size()];
		for (int i = 0; i < fields.length; i++) {
			fields[i] = entries.get(order.get(i));
		}
		return fields;
	}

	/**
	 * The model's fields in write order - the order the model's visitFields
	 * issues them in. Captured once at generated model construction.
	 */
	static Field[] writeOrderFields(BaseObjectModel<?> model) {
		return model.fields().toArray(new Field[0]);
	}

	/**
	 * The writer-facing key (wkey) of each write-ordered field, in write order.
	 * The wkey is the pre-escaped form the JSON writer emits without further
	 * escaping; reading it positionally from this array keeps the generated
	 * visitFields free of Field indirection on the write path.
	 */
	static Object[] writerKeys(BaseObjectModel<?> model) {
		java.util.List<Field> fields = model.fields();
		Object[] keys = new Object[fields.size()];
		for (int i = 0; i < keys.length; i++) {
			Field f = fields.get(i);
			keys[i] = f instanceof BeanField bf ? bf.wkey : f.key();
		}
		return keys;
	}

	/**
	 * The value-visit emission plan for one field: the conversion applied to the
	 * boxed field value and the visitor method it feeds. The nullChecked flag
	 * mirrors the field's literal visit semantics: String, temporal and UUID
	 * values issue visitNull for null, primitive value types never do.
	 */
	private record VisitEmission(ClassDesc castDesc, String convMethod, MethodTypeDesc convMtd,
			String visitorMethod, MethodTypeDesc visitorMtd, boolean nullChecked) {
		/**
		 * The skip plan: the field's literal visit() emits nothing at all (a
		 * write-only field has no accessor, so there is no value to read back);
		 * the collapsed visitFields emits nothing for it, not even the key.
		 */
		static final VisitEmission SKIP = new VisitEmission(null, null, null, null, null, false);
	}

	/**
	 * Classifies a field's model type for the collapsed visitFields. The visit
	 * semantics follow the model's type, exactly as both the literal BeanField
	 * subclasses and the generated field classes dispatch on it: String,
	 * TemporalAccessor and UUID types issue their typed visitor call behind a
	 * null check, primitive number/boolean types issue the unboxed typed call
	 * with no null check, and every other type (custom models, big numbers,
	 * chars, enums, wrappers, object/list/map shapes) falls back to the field
	 * model's tryVisit - which is exactly what the literal base BeanField.visit
	 * and the generated field classes issue, so behavior is identical.
	 */
	private static VisitEmission emissionFor(Class<?> modelType) {
		if (modelType == null) {
			return null;
		}
		if (modelType == String.class) {
			return new VisitEmission(CD_STRING, null, null, "visitString", MTD_VISIT_STRING, true);
		}
		if (TemporalAccessor.class.isAssignableFrom(modelType)) {
			return new VisitEmission(CD_TEMPORAL_ACCESSOR, null, null, "visitTemporal", MTD_VISIT_TEMPORAL, true);
		}
		if (UUID.class.isAssignableFrom(modelType)) {
			return new VisitEmission(CD_UUID, null, null, "visitUUID", MTD_VISIT_UUID, true);
		}
		if (modelType == int.class) {
			return new VisitEmission(CD_INTEGER, "intValue", MTD_INT_VALUE, "visitInt", MTD_VISIT_INT, false);
		}
		if (modelType == long.class) {
			return new VisitEmission(CD_LONG, "longValue", MTD_LONG_VALUE, "visitLong", MTD_VISIT_LONG, false);
		}
		if (modelType == double.class) {
			return new VisitEmission(CD_DOUBLE, "doubleValue", MTD_DOUBLE_VALUE, "visitDouble", MTD_VISIT_DOUBLE, false);
		}
		if (modelType == float.class) {
			return new VisitEmission(CD_FLOAT, "floatValue", MTD_FLOAT_VALUE, "visitFloat", MTD_VISIT_FLOAT, false);
		}
		if (modelType == boolean.class) {
			return new VisitEmission(CD_BOOLEAN, "booleanValue", MTD_BOOLEAN_VALUE, "visitBoolean", MTD_VISIT_BOOLEAN, false);
		}
		return null;
	}

	/**
	 * Emits the collapsed visitFields: one unrolled field sequence in write
	 * order. Each field issues visitor.visitObjectField(wkey) with the
	 * pre-escaped writer key loaded from its dedicated instance field, then the
	 * field value's visit, mirroring the field's own visit semantics exactly:
	 * null-checked typed calls for String/temporal/UUID types, direct unboxed
	 * typed calls for primitive value types, and the field model's tryVisit for
	 * everything else (what the literal base BeanField.visit issues). Object
	 * values are loaded into a local variable slot before the null check.
	 */
	private static void emitVisitFields(CodeBuilder cob, ClassDesc genDesc, java.util.List<VisitEmission> emissions) {
		for (int i = 0; i < emissions.size(); i++) {
			VisitEmission e = emissions.get(i);
			if (e == VisitEmission.SKIP) {
				// Write-only field: the literal Field.visit emits nothing, so
				// neither the key nor a value is issued.
				continue;
			}
			// visitor.visitObjectField(this.djomoWKey{i})
			cob.aload(2);
			cob.aload(0);
			cob.getfield(genDesc, wkeyFieldName(i), ConstantDescs.CD_Object);
			cob.invokeinterface(CD_VISITOR, "visitObjectField", MTD_VISIT_OBJECT_FIELD);
			// slot 3: Object value = this.djomoWriteField{i}.get(source)
			cob.aload(0);
			cob.getfield(genDesc, writeFieldName(i), CD_FIELD);
			cob.aload(1);
			cob.invokeinterface(CD_FIELD, "get", MTD_FIELD_GET);
			cob.astore(3);
			if (e == null) {
				// Fallback, exactly the literal base BeanField.visit: the field
				// model's tryVisit(value, visitor), null handling included.
				cob.aload(0);
				cob.getfield(genDesc, writeModelName(i), CD_MODEL);
				cob.aload(3);
				cob.aload(2);
				cob.invokeinterface(CD_MODEL, "tryVisit", MTD_MODEL_TRY_VISIT);
			} else if (e.nullChecked()) {
				// Null-checked typed call, like the literal StringField,
				// TemporalField and UUIDField visits.
				Label lNull = cob.newLabel();
				Label lEnd = cob.newLabel();
				cob.aload(3);
				cob.branch(Opcode.IFNULL, lNull);
				emitTypedVisit(cob, e);
				cob.goto_(lEnd);
				cob.labelBinding(lNull);
				cob.aload(2);
				cob.invokeinterface(CD_VISITOR, "visitNull", MTD_VOID_INIT);
				cob.labelBinding(lEnd);
			} else {
				// Primitive value type: no null check, like the literal
				// IntField/LongField/DoubleField/FloatField/BooleanField visits.
				emitTypedVisit(cob, e);
			}
		}
		cob.return_();
	}

	/**
	 * Emits the typed visitor call for one emission plan: the visitor receiver,
	 * then the boxed field value cast (and optionally converted) to the plan's
	 * value type.
	 */
	private static void emitTypedVisit(CodeBuilder cob, VisitEmission e) {
		cob.aload(2);
		cob.aload(3);
		cob.checkcast(e.castDesc());
		if (e.convMethod() != null) {
			cob.invokevirtual(e.castDesc(), e.convMethod(), e.convMtd());
		}
		cob.invokeinterface(CD_VISITOR, e.visitorMethod(), e.visitorMtd());
	}

	private static List<String> canonicalOrder(java.util.Collection<String> names) {
		TreeMap<Integer, List<String>> byLength = new TreeMap<>();
		for (String name : names) {
			byLength.computeIfAbsent(name.length(), l -> new ArrayList<>()).add(name);
		}
		List<String> sorted = new ArrayList<>(names.size());
		for (List<String> group : byLength.values()) {
			group.sort(null);
			sorted.addAll(group);
		}
		return sorted;
	}

	static ObjectModel<?> tryGenerate(ObjectModel<?> literalModel, Type type, ModelContext context) {
		if (IN_NATIVE_IMAGE) {
			return null;
		}
		try {
			return doGenerate(literalModel, type, context);
		} catch (Throwable ignored) {
			return null;
		}
	}

	private static ObjectModel<?> doGenerate(ObjectModel<?> literalModel, Type type, ModelContext context)
			throws Throwable {
		if (!(literalModel instanceof BaseObjectModel<?> base)) {
			return null;
		}
		Map<CharSequence, Field> entries = base.fieldLookup().originalEntries();
		if (entries.isEmpty()) {
			return null;
		}

		// Each entry carries the original (unescaped) source key and its
		// Field, so both key forms come from one structure: the normalized
		// tree matches escape-expansion forms (so escaped-text queries hit)
		// and the source-key tree matches the raw forms (so raw queries hit).
		// Field indexes are positions in the canonical order of the raw source
		// keys - the same order the generated constructor builds the fields
		// array in - resolved here positionally, with no correlation between
		// escaped and original keys.
		List<String> rawNames = new ArrayList<>(entries.size());
		for (CharSequence key : entries.keySet()) {
			rawNames.add(key.toString());
		}
		List<String> order = canonicalOrder(rawNames);
		Map<String, Integer> nameIndex = new HashMap<>(order.size() * 2);
		for (int i = 0; i < order.size(); i++) {
			nameIndex.put(order.get(i), i);
		}

		TreeMap<Integer, List<String>> byLength = new TreeMap<>();
		TreeMap<Integer, List<String>> origByLength = new TreeMap<>();
		for (Map.Entry<CharSequence, Field> entry : entries.entrySet()) {
			String raw = entry.getKey().toString();
			if (hasHighChar(raw)) {
				String normalized = new String(CharSequenceLookup.normalize(raw));
				nameIndex.put(normalized, nameIndex.get(raw));
				origByLength.computeIfAbsent(raw.length(), l -> new ArrayList<>()).add(raw);
				byLength.computeIfAbsent(normalized.length(), l -> new ArrayList<>()).add(normalized);
			} else {
				byLength.computeIfAbsent(raw.length(), l -> new ArrayList<>()).add(raw);
			}
		}
		List<String[]> groups = new ArrayList<>();
		for (List<String> group : byLength.values()) {
			group.sort(null);
			groups.add(group.toArray(new String[0]));
		}
		List<String[]> origGroups = new ArrayList<>();
		for (List<String> group : origByLength.values()) {
			group.sort(null);
			origGroups.add(group.toArray(new String[0]));
		}

		Class<?> parent = literalModel.getClass();
		Class<?> rawType = base.getType();

		// Generated classes reference the modeled type by binary name, resolved
		// through this generator's loader. A type defined by a different loader
		// is a distinct, incompatible class at runtime: name resolution would
		// silently bind to whatever the generator's loader sees (possibly an
		// unrelated same-named class), producing instances of the wrong class.
		// Fall back to the literal model for such types, compared by loader
		// reference equality.
		if (rawType != null && rawType.getClassLoader() != GENERATOR_LOADER) {
			return null;
		}

		Object[] parentArgs;
		boolean emitBeanMaker = false;
		Method builderStaticMethod = null;
		Method builderBuildMethod = null;
		Class<?> builderClass = null;
		RecordMakerInfo recordMaker = null;

		if (literalModel instanceof RecordModel<?> recordModel) {
			parentArgs = new Object[] { type, context, recordModel.constructor };
			recordMaker = RECORD_MAKERS.get(rawType);
		} else if (literalModel instanceof BuilderModel builderModel) {
			parentArgs = new Object[] { type, context, builderModel.builderMethod, builderModel.buildMethod };
			if (rawType != null) {
				outer: for (Method method : rawType.getMethods()) {
					if (!Modifier.isStatic(method.getModifiers()) || !Modifier.isPublic(method.getModifiers())
							|| method.getParameterCount() != 0) {
						continue;
					}
					String name = method.getName();
					if (!name.contains("builder") && !name.contains("Builder")) {
						continue;
					}
					Class<?> bc = method.getReturnType();
					if (!Modifier.isPublic(bc.getModifiers())) {
						continue;
					}
					try {
						Method bm = bc.getMethod("build");
						if (Modifier.isPublic(bm.getModifiers()) && bm.getParameterCount() == 0
								&& bm.getReturnType().equals(rawType)) {
							builderStaticMethod = method;
							builderBuildMethod = bm;
							builderClass = bc;
							break outer;
						}
					} catch (NoSuchMethodException e) {
						// not a builder factory for this method
					}
				}
			}
		} else if (literalModel instanceof BeanModel) {
			MethodHandle beanConstructor = null;
			if (rawType != null && !Modifier.isAbstract(rawType.getModifiers())) {
				try {
					Constructor<?> beanCtor = rawType.getConstructor();
					if (beanCtor != null) {
						beanConstructor = LOOKUP.unreflectConstructor(beanCtor);
					}
				} catch (NoSuchMethodException e) {
					// no public no-arg constructor
				}
			}
			parentArgs = new Object[] { type, context, beanConstructor };
			emitBeanMaker = beanConstructor != null;
		} else {
			return null;
		}

		Constructor<?> parentCtor = findParentConstructor(parent, parentArgs);
		if (parentCtor == null) {
			return null;
		}

		// The write-order field sequence the collapsed visitFields unrolls: one
		// emission plan per field in the model's write order (its sortedFields).
		java.util.List<Field> writeFields = base.fields();
		java.util.List<VisitEmission> emissions = new ArrayList<>(writeFields.size());
		for (Field f : writeFields) {
			Model m = f.model();
			emissions.add(f instanceof BeanField.WriteOnlyField ? VisitEmission.SKIP
					: m == null ? null : emissionFor(m.getType()));
		}
		Class<?>[] paramTypes = parentCtor.getParameterTypes();
		ClassDesc[] ctorParamDescs = Arrays.stream(paramTypes)
				.map(t -> t.describeConstable().orElseThrow())
				.toArray(ClassDesc[]::new);
		ClassDesc parentDesc = parent.describeConstable().orElseThrow();
		MethodTypeDesc superCtorMtd = MethodTypeDesc.of(ConstantDescs.CD_void, ctorParamDescs);
		MethodType generatedCtorType = MethodType.methodType(void.class, paramTypes);

		String genName = "com.bigcloud.djomo.object.DjomoModel_" + sanitize(simpleNameOf(type));
		ClassDesc genDesc = ClassDesc.of(genName);
		final RecordMakerInfo finalRecordMaker = recordMaker;
		final boolean beanMaker = emitBeanMaker;
		final List<String[]> finalOrigGroups = origGroups;
		final Method builderStatic = builderStaticMethod;
		final Method builderBuild = builderBuildMethod;
		final ClassDesc builderClassDesc = builderClass == null ? null
				: builderClass.describeConstable().orElseThrow();

		byte[] bytes = ClassFile.of().build(genDesc, cb -> {
			cb.withSuperclass(parentDesc);
			cb.withField(FIELDS_FIELD, CD_FIELD_ARRAY, ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL);
			for (int i = 0; i < emissions.size(); i++) {
				VisitEmission e = emissions.get(i);
				if (e == VisitEmission.SKIP) {
					continue;
				}
				cb.withField(wkeyFieldName(i), ConstantDescs.CD_Object, ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL);
				cb.withField(writeFieldName(i), CD_FIELD, ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL);
				if (e == null) {
					cb.withField(writeModelName(i), CD_MODEL, ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL);
				}
			}

			// Constructor
			cb.withMethodBody(ConstantDescs.INIT_NAME, superCtorMtd, ClassFile.ACC_PUBLIC, cob -> {
				cob.aload(0);
				for (int i = 1; i <= paramTypes.length; i++) {
					cob.aload(i);
				}
				cob.invokespecial(parentDesc, ConstantDescs.INIT_NAME, superCtorMtd);
				cob.aload(0);
				cob.aload(0);
				cob.invokestatic(CD_OBJECT_MODEL_GENERATOR, "collectFields", MTD_COLLECT_FIELDS);
				cob.putfield(genDesc, FIELDS_FIELD, CD_FIELD_ARRAY);
				// Distribute the write-order arrays into dedicated per-field
				// instance fields; the arrays here are constructor-local temps.
				cob.aload(0);
				cob.invokestatic(CD_OBJECT_MODEL_GENERATOR, "writeOrderFields", MTD_WRITE_ORDER_FIELDS);
				cob.astore(paramTypes.length + 1);
				cob.aload(0);
				cob.invokestatic(CD_OBJECT_MODEL_GENERATOR, "writerKeys", MTD_WRITER_KEYS);
				cob.astore(paramTypes.length + 2);
				for (int i = 0; i < emissions.size(); i++) {
					if (emissions.get(i) == VisitEmission.SKIP) {
						continue;
					}
					cob.aload(0);
					cob.aload(paramTypes.length + 1);
						pushInt(cob, i);
						cob.aaload();
						cob.putfield(genDesc, writeFieldName(i), CD_FIELD);
						cob.aload(0);
						cob.aload(paramTypes.length + 2);
						pushInt(cob, i);
						cob.aaload();
						cob.putfield(genDesc, wkeyFieldName(i), ConstantDescs.CD_Object);
						if (emissions.get(i) == null) {
							cob.aload(0);
							cob.aload(paramTypes.length + 1);
							pushInt(cob, i);
							cob.aaload();
							cob.invokeinterface(CD_FIELD, "model", MTD_FIELD_MODEL);
							cob.putfield(genDesc, writeModelName(i), CD_MODEL);
						}
				}
				if (finalRecordMaker != null) {
					cob.aload(0);
					cob.aload(0);
					cob.invokevirtual(CD_BASE_MODEL, "getType", MTD_GET_TYPE);
					cob.invokestatic(CD_OBJECT_MODEL_GENERATOR, "makerFactory", MTD_MAKER_FACTORY);
					cob.putfield(genDesc, MAKER_FACTORY_FIELD, CD_SUPPLIER);
				}
				cob.return_();
			});

			// getField(CharSequence)
			cb.withMethodBody("getField", MTD_GET_FIELD, ClassFile.ACC_PUBLIC, cob -> {
				emitGetField(cob, genDesc, groups, nameIndex, finalOrigGroups);
			});

			// visitFields(Object, Visitor): the collapsed write-order field sequence
			cb.withMethodBody("visitFields", MTD_VISIT_FIELDS, ClassFile.ACC_PUBLIC, cob -> {
				emitVisitFields(cob, genDesc, emissions);
			});

			// Bean maker(): construct directly
			if (beanMaker) {
				ClassDesc beanDesc = rawType.describeConstable().orElseThrow();
				cb.withMethodBody("maker", MTD_MAKER, ClassFile.ACC_PUBLIC, cob -> {
					cob.new_(beanDesc);
					cob.dup();
					cob.invokespecial(beanDesc, ConstantDescs.INIT_NAME, MTD_VOID_INIT);
					cob.areturn();
				});
			}

			// Builder maker()/make(): direct static and virtual calls
			if (builderStatic != null && builderBuild != null) {
				ClassDesc rawDesc = rawType.describeConstable().orElseThrow();
				MethodTypeDesc builderFactoryDesc = MethodTypeDesc.of(builderClassDesc);
				MethodTypeDesc buildDesc = MethodTypeDesc.of(rawDesc);
				cb.withMethodBody("maker", MTD_MAKER, ClassFile.ACC_PUBLIC, cob -> {
					cob.invokestatic(rawDesc, builderStatic.getName(), builderFactoryDesc);
					cob.areturn();
				});
				cb.withMethodBody("make", MTD_MAKE, ClassFile.ACC_PUBLIC, cob -> {
					cob.aload(1);
					cob.checkcast(builderClassDesc);
					cob.invokevirtual(builderClassDesc, builderBuild.getName(), buildDesc);
					cob.areturn();
				});
			}

			// Record typed-maker overrides (direct instantiation + interface invoke)
			if (finalRecordMaker != null) {
				cb.withField(MAKER_FACTORY_FIELD, CD_SUPPLIER, ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL);
				cb.withMethodBody("maker", MTD_MAKER, ClassFile.ACC_PUBLIC, cob -> {
					cob.aload(0);
					cob.getfield(genDesc, MAKER_FACTORY_FIELD, CD_SUPPLIER);
					cob.invokeinterface(CD_SUPPLIER, "get", MTD_SUPPLIER_GET);
					cob.areturn();
				});
				cb.withMethodBody("make", MTD_MAKE, ClassFile.ACC_PUBLIC, cob -> {
					Label lFallback = cob.newLabel();
					cob.aload(1);
					cob.instanceOf(CD_RECORD_MAKER);
					cob.branch(Opcode.IFEQ, lFallback);
					cob.aload(1);
					cob.checkcast(CD_RECORD_MAKER);
					cob.invokeinterface(CD_RECORD_MAKER, "make", MTD_MAKER);
					cob.areturn();
					cob.labelBinding(lFallback);
					cob.aload(0);
					cob.aload(1);
					cob.invokespecial(CD_RECORD_MODEL, "make", MTD_MAKE);
					cob.areturn();
				});
				cb.withMethodBody("componentSetter", MTD_COMPONENT_SETTER, ClassFile.ACC_PROTECTED, cob -> {
					cob.aload(0);
					cob.invokevirtual(CD_BASE_MODEL, "getType", MTD_GET_TYPE);
					cob.invokestatic(CD_OBJECT_MODEL_GENERATOR, "componentSetters", MTD_COMPONENT_SETTERS);
					cob.iload(1);
					cob.aaload();
					cob.areturn();
				});
			}
		});

		MethodHandles.Lookup hidden = LOOKUP.defineHiddenClass(bytes, true);
		MethodHandle ctor = hidden.findConstructor(hidden.lookupClass(), generatedCtorType);
		return (ObjectModel<?>) ctor.invokeWithArguments(parentArgs);
	}

	/**
	 * Generates the hidden strongly typed maker class for a record type.
	 * Primitive components are stored as unboxed primitives with a bitmask
	 * tracking assignment so unset required primitives throw NPE on make(),
	 * matching the literal Object[] maker behavior without boxing overhead.
	 */
	private static RecordMakerInfo generateRecordMaker(Class<?> recordType, MethodType constructorType) {
		ClassDesc makerDesc = ClassDesc
				.of("com.bigcloud.djomo.object.DjomoMaker_" + sanitize(recordType.getSimpleName()));
		ClassDesc recordDesc = recordType.describeConstable().orElseThrow();
		List<Class<?>> paramTypes = constructorType.parameterList();
		int count = paramTypes.size();

		List<ClassDesc> paramDescs = new ArrayList<>(count);
		int[] primitiveIndex = new int[count];
		int primitiveCount = 0;
		for (int i = 0; i < count; i++) {
			Class<?> pt = paramTypes.get(i);
			paramDescs.add(pt.describeConstable().orElseThrow());
			if (pt.isPrimitive()) {
				primitiveIndex[i] = primitiveCount++;
			} else {
				primitiveIndex[i] = -1;
			}
		}

		final int maskFieldCount = (primitiveCount + 31) / 32;
		final int totalPrimitives = primitiveCount;
		MethodTypeDesc ctorMtd = MethodTypeDesc.of(ConstantDescs.CD_void, paramDescs);

		byte[] bytes = ClassFile.of().build(makerDesc, cb -> {
			cb.withSuperclass(ConstantDescs.CD_Object);
			cb.withInterfaceSymbols(CD_RECORD_MAKER);

			for (int i = 0; i < count; i++) {
				cb.withField("f" + i, paramDescs.get(i), ClassFile.ACC_PRIVATE);
			}
			for (int m = 0; m < maskFieldCount; m++) {
				cb.withField("m" + m, ConstantDescs.CD_int, ClassFile.ACC_PRIVATE);
			}

			cb.withMethodBody(ConstantDescs.INIT_NAME, MTD_VOID_INIT, ClassFile.ACC_PUBLIC, cob -> {
				cob.aload(0);
				cob.invokespecial(ConstantDescs.CD_Object, ConstantDescs.INIT_NAME, MTD_VOID_INIT);
				cob.return_();
			});

			// public static RecordMaker create(): factory method used to build the
			// LambdaMetafactory call site. Passing a hidden-class constructor handle
			// to LambdaMetafactory.metafactory triggers an internal NPE in
			// InnerClassLambdaMetafactory (JDK 25); a static factory method handle
			// is accepted.
			cb.withMethodBody("create", MethodTypeDesc.of(CD_RECORD_MAKER),
					ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, cob -> {
					cob.new_(makerDesc);
					cob.dup();
					cob.invokespecial(makerDesc, ConstantDescs.INIT_NAME, MTD_VOID_INIT);
					cob.areturn();
				});

			// public Object make()
			cb.withMethodBody("make", MTD_MAKER, ClassFile.ACC_PUBLIC, cob -> {
				if (totalPrimitives > 0) {
					Label lThrowNpe = cob.newLabel();
					for (int m = 0; m < maskFieldCount; m++) {
						int bitsInWord = Math.min(32, totalPrimitives - m * 32);
						int expectedMask = bitsInWord == 32 ? -1 : ((1 << bitsInWord) - 1);
						cob.aload(0);
						cob.getfield(makerDesc, "m" + m, ConstantDescs.CD_int);
						pushInt(cob, expectedMask);
						cob.if_icmpne(lThrowNpe);
					}
					Label lConstruct = cob.newLabel();
					cob.goto_(lConstruct);

					cob.labelBinding(lThrowNpe);
					cob.new_(CD_NPE);
					cob.dup();
					cob.invokespecial(CD_NPE, ConstantDescs.INIT_NAME, MTD_VOID_INIT);
					cob.athrow();

					cob.labelBinding(lConstruct);
				}

				cob.new_(recordDesc);
				cob.dup();
				for (int i = 0; i < count; i++) {
					cob.aload(0);
					cob.getfield(makerDesc, "f" + i, paramDescs.get(i));
				}
				cob.invokespecial(recordDesc, ConstantDescs.INIT_NAME, ctorMtd);
				cob.areturn();
			});

			// static void setI(Object maker, Object value)
			for (int i = 0; i < count; i++) {
				final int index = i;
				final Class<?> ptype = paramTypes.get(i);
				final int primIdx = primitiveIndex[i];
				cb.withMethodBody("set" + i,
						MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_Object, ConstantDescs.CD_Object),
						ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, cob -> {
							cob.aload(0);
							cob.checkcast(makerDesc);
							if (ptype.isPrimitive()) {
								cob.dup(); // keep maker ref for mask update
								cob.aload(1);
								ClassDesc wrapper = PRIMITIVE_WRAPPER.get(ptype).describeConstable().orElseThrow();
								cob.checkcast(wrapper);
								cob.invokevirtual(wrapper, unboxMethodName(ptype),
										MethodTypeDesc.of(paramDescs.get(index)));
								cob.putfield(makerDesc, "f" + index, paramDescs.get(index));

								int word = primIdx / 32;
								int bit = 1 << (primIdx % 32);
								cob.dup();
								cob.getfield(makerDesc, "m" + word, ConstantDescs.CD_int);
								pushInt(cob, bit);
								cob.ior();
								cob.putfield(makerDesc, "m" + word, ConstantDescs.CD_int);
							} else {
								cob.aload(1);
								cob.checkcast(paramDescs.get(index));
								cob.putfield(makerDesc, "f" + index, paramDescs.get(index));
							}
							cob.return_();
						});
			}
		});

		try {
			Class<?> makerClass = LOOKUP.defineHiddenClass(bytes, true).lookupClass();
			MethodHandle factoryHandle = LOOKUP.findStatic(makerClass, "create",
					MethodType.methodType(RecordMaker.class));
			java.lang.invoke.CallSite site = java.lang.invoke.LambdaMetafactory.metafactory(
					LOOKUP,
					"get",
					MethodType.methodType(java.util.function.Supplier.class),
					MethodType.methodType(Object.class),
					factoryHandle,
					MethodType.methodType(RecordMaker.class));
			@SuppressWarnings("unchecked")
			java.util.function.Supplier<RecordMaker> makerFactory =
					(java.util.function.Supplier<RecordMaker>) site.getTarget().invokeExact();

			MethodHandle[] setters = new MethodHandle[count];
			MethodType setterType = MethodType.methodType(void.class, Object.class, Object.class);
			for (int i = 0; i < count; i++) {
				setters[i] = LOOKUP.findStatic(makerClass, "set" + i, setterType);
			}
			return new RecordMakerInfo(makerFactory, setters);
		} catch (Throwable e) {
			throw new RuntimeException(e);
		}
	}

	private static String unboxMethodName(Class<?> primitive) {
		if (primitive == int.class) {
			return "intValue";
		}
		if (primitive == long.class) {
			return "longValue";
		}
		if (primitive == double.class) {
			return "doubleValue";
		}
		if (primitive == float.class) {
			return "floatValue";
		}
		if (primitive == boolean.class) {
			return "booleanValue";
		}
		if (primitive == char.class) {
			return "charValue";
		}
		if (primitive == byte.class) {
			return "byteValue";
		}
		if (primitive == short.class) {
			return "shortValue";
		}
		throw new IllegalArgumentException("Not a primitive: " + primitive);
	}

	private static Constructor<?> findParentConstructor(Class<?> parent, Object[] args) {
		for (Constructor<?> ctor : parent.getDeclaredConstructors()) {
			if (!Modifier.isPublic(ctor.getModifiers())) {
				continue;
			}
			Class<?>[] params = ctor.getParameterTypes();
			if (params.length != args.length) {
				continue;
			}
			boolean matches = true;
			for (int i = 0; i < args.length; i++) {
				if (args[i] == null) {
					if (params[i].isPrimitive()) {
						matches = false;
						break;
					}
				} else if (!params[i].isAssignableFrom(args[i].getClass())) {
					matches = false;
					break;
				}
			}
			if (matches) {
				return ctor;
			}
		}
		return null;
	}

	/**
	 * Emits the compiled getField. Local slots:
	 * 0=this, 1=name, 2=buffer, 3=offset, 4=length, 5=CharArraySequence, 6=scratch char.
	 * <p>
	 * When the model has source keys containing characters above 126, a second
	 * length dispatch and decision tree over the original (unescaped) source keys
	 * is emitted on each input mode's null path, using the same inlined
	 * char-by-char comparison logic as the normalized keys. There is no
	 * pre-scan of the incoming key, no per-candidate method call, and no
	 * delegation to the literal trie lookup. Both trees resolve their leaves
	 * through {@code nameIndex}, which carries each field's index under both
	 * its raw and its escape-expansion form.
	 */
	private static void emitGetField(CodeBuilder cob, ClassDesc genDesc, List<String[]> groups,
			Map<String, Integer> nameIndex, List<String[]> origGroups) {
		final Label lCharAt = cob.newLabel();
		final boolean hasOrig = !origGroups.isEmpty();

		cob.aload(1);
		cob.instanceOf(CD_CHAR_ARRAY_SEQUENCE);
		cob.branch(Opcode.IFEQ, lCharAt);

		// --- CharArraySequence fast path: direct buffer access ---
		cob.aload(1);
		cob.checkcast(CD_CHAR_ARRAY_SEQUENCE);
		cob.astore(5);
		cob.aload(5);
		cob.getfield(CD_CHAR_ARRAY_SEQUENCE, "buffer", CD_CHAR_ARRAY);
		cob.astore(2);
		cob.aload(5);
		cob.getfield(CD_CHAR_ARRAY_SEQUENCE, "start", ConstantDescs.CD_int);
		cob.istore(3);
		cob.aload(5);
		cob.getfield(CD_CHAR_ARRAY_SEQUENCE, "len", ConstantDescs.CD_int);
		cob.istore(4);
		final Label lNullArr = cob.newLabel();
		emitDispatch(cob, genDesc, groups, nameIndex, true, lNullArr);
		cob.labelBinding(lNullArr);
		if (hasOrig) {
			final Label lArrOrigNull = cob.newLabel();
			emitDispatch(cob, genDesc, origGroups, nameIndex, true, lArrOrigNull);
			cob.labelBinding(lArrOrigNull);
		}
		cob.aconst_null();
		cob.areturn();

		// --- Generic CharSequence fallback path: charAt ---
		cob.labelBinding(lCharAt);
		cob.aload(1);
		cob.invokeinterface(CD_CHAR_SEQUENCE, "length", MTD_LENGTH);
		cob.istore(4);
		cob.aconst_null();
		cob.astore(2);
		cob.iconst_0();
		cob.istore(3);
		final Label lNullChar = cob.newLabel();
		emitDispatch(cob, genDesc, groups, nameIndex, false, lNullChar);
		cob.labelBinding(lNullChar);
		if (hasOrig) {
			final Label lCharOrigNull = cob.newLabel();
			emitDispatch(cob, genDesc, origGroups, nameIndex, false, lCharOrigNull);
			cob.labelBinding(lCharOrigNull);
		}
		cob.aconst_null();
		cob.areturn();
	}

	private static boolean hasHighChar(CharSequence cs) {
		for (int i = 0; i < cs.length(); i++) {
			if (cs.charAt(i) > 126) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Dispatches by key length using a single check when only one length exists,
	 * or a tableswitch across the min..max key lengths.
	 */
	private static void emitDispatch(CodeBuilder cob, ClassDesc genDesc, List<String[]> groups,
			Map<String, Integer> nameIndex, boolean arrayMode, Label lNull) {
		if (groups.size() == 1) {
			String[] group = groups.get(0);
			cob.iload(4);
			pushInt(cob, group[0].length());
			cob.if_icmpne(lNull);
			emitGroupTree(cob, genDesc, group, 0, nameIndex, arrayMode, lNull);
			return;
		}

		int minLen = groups.get(0)[0].length();
		int maxLen = groups.get(groups.size() - 1)[0].length();

		// Use tableswitch when density is reasonable; otherwise fall back to linear checks
		if (maxLen - minLen <= groups.size() * 2 + 8) {
			Map<Integer, Label> lenLabels = new HashMap<>();
			List<SwitchCase> cases = new ArrayList<>(groups.size());
			for (String[] group : groups) {
				int len = group[0].length();
				Label lbl = cob.newLabel();
				lenLabels.put(len, lbl);
				cases.add(SwitchCase.of(len, lbl));
			}
			cob.iload(4);
			cob.tableswitch(minLen, maxLen, lNull, cases);

			for (String[] group : groups) {
				cob.labelBinding(lenLabels.get(group[0].length()));
				emitGroupTree(cob, genDesc, group, 0, nameIndex, arrayMode, lNull);
			}
		} else {
			for (String[] group : groups) {
				Label next = cob.newLabel();
				cob.iload(4);
				pushInt(cob, group[0].length());
				cob.if_icmpne(next);
				emitGroupTree(cob, genDesc, group, 0, nameIndex, arrayMode, lNull);
				cob.labelBinding(next);
			}
			cob.goto_(lNull);
		}
	}

	/**
	 * Emits the compiled decision tree for one length group:
	 * 1. Verifies any shared prefix characters between {@code pos} and {@code d}.
	 * 2. If only one candidate remains, returns its Field.
	 * 3. Otherwise branches on character {@code d} via switch or comparisons.
	 */
	private static void emitGroupTree(CodeBuilder cob, ClassDesc genDesc, String[] group, int pos,
			Map<String, Integer> nameIndex, boolean arrayMode, Label lNull) {
		final int len = group[0].length();
		final int d = group.length == 1 ? len : firstDiffPosition(group, pos);

		// Verify all shared prefix characters from pos up to d - 1
		final String sample = group[0];
		for (int i = pos; i < d; i++) {
			emitLoadChar(cob, arrayMode, i);
			emitCheckExpectedChar(cob, sample.charAt(i), lNull);
		}

		if (group.length == 1) {
			cob.aload(0);
			cob.getfield(genDesc, FIELDS_FIELD, CD_FIELD_ARRAY);
			pushInt(cob, nameIndex.get(sample));
			cob.aaload();
			cob.areturn();
			return;
		}

		// Branch on the differing character at index d
		emitLoadChar(cob, arrayMode, d);
		cob.istore(6);

		TreeMap<Character, Label> cases = new TreeMap<>();
		for (String name : group) {
			cases.putIfAbsent(name.charAt(d), cob.newLabel());
		}

		if (cases.size() >= 3) {
			char minChar = cases.firstKey();
			char maxChar = cases.lastKey();
			List<SwitchCase> switchCases = new ArrayList<>(cases.size());
			for (Map.Entry<Character, Label> e : cases.entrySet()) {
				switchCases.add(SwitchCase.of(e.getKey(), e.getValue()));
			}
			cob.iload(6);
			if (maxChar - minChar <= cases.size() * 2) {
				cob.tableswitch(minChar, maxChar, lNull, switchCases);
			} else {
				cob.lookupswitch(lNull, switchCases);
			}
		} else {
			for (Map.Entry<Character, Label> e : cases.entrySet()) {
				cob.iload(6);
				pushInt(cob, e.getKey());
				cob.if_icmpeq(e.getValue());
			}
			cob.goto_(lNull);
		}

		for (Map.Entry<Character, Label> e : cases.entrySet()) {
			cob.labelBinding(e.getValue());
			String[] subgroup = subgroup(group, d, e.getKey());
			emitGroupTree(cob, genDesc, subgroup, d + 1, nameIndex, arrayMode, lNull);
		}
	}

	/**
	 * Compares the char on top of the stack against {@code expected},
	 * branching to {@code lNull} on mismatch.
	 */
	private static void emitCheckExpectedChar(CodeBuilder cob, char expected, Label lNull) {
		pushInt(cob, expected);
		cob.if_icmpne(lNull);
	}

	private static String[] subgroup(String[] group, int pos, char value) {
		List<String> out = new ArrayList<>();
		for (String name : group) {
			if (name.charAt(pos) == value) {
				out.add(name);
			}
		}
		return out.toArray(new String[0]);
	}

	private static int firstDiffPosition(String[] group, int pos) {
		final int len = group[0].length();
		for (int i = pos; i < len; i++) {
			char c = group[0].charAt(i);
			for (int j = 1; j < group.length; j++) {
				if (group[j].charAt(i) != c) {
					return i;
				}
			}
		}
		return len;
	}

	private static void emitLoadChar(CodeBuilder cob, boolean arrayMode, int pos) {
		if (arrayMode) {
			cob.aload(2);
			cob.iload(3);
			if (pos != 0) {
				pushInt(cob, pos);
				cob.iadd();
			}
			cob.caload();
		} else {
			cob.aload(1);
			pushInt(cob, pos);
			cob.invokeinterface(CD_CHAR_SEQUENCE, "charAt", MTD_CHAR_AT);
		}
	}

	private static void pushInt(CodeBuilder cob, int value) {
		if (value >= -1 && value <= 5) {
			switch (value) {
			case -1:
				cob.iconst_m1();
				break;
			case 0:
				cob.iconst_0();
				break;
			case 1:
				cob.iconst_1();
				break;
			case 2:
				cob.iconst_2();
				break;
			case 3:
				cob.iconst_3();
				break;
			case 4:
				cob.iconst_4();
				break;
			default:
				cob.iconst_5();
				break;
			}
		} else if (value >= -128 && value <= 127) {
			cob.bipush(value);
		} else if (value >= -32768 && value <= 32767) {
			cob.sipush(value);
		} else {
			cob.ldc(value);
		}
	}

	private static String simpleNameOf(Type type) {
		if (type instanceof Class<?> c) {
			return c.getSimpleName();
		}
		return type.getTypeName();
	}

	private static String sanitize(String value) {
		if (value == null || value.isEmpty()) {
			return "_";
		}
		StringBuilder sb = new StringBuilder(value.length() + 1);
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			sb.append(Character.isJavaIdentifierPart(c) ? c : '_');
		}
		if (!Character.isJavaIdentifierStart(sb.charAt(0))) {
			sb.insert(0, '_');
		}
		return sb.toString();
	}
}
