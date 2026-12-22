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
import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.Opcode;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.temporal.TemporalAccessor;
import java.util.Arrays;
import java.util.UUID;

import com.bigcloud.djomo.api.ListModel;
import com.bigcloud.djomo.api.Model;
import com.bigcloud.djomo.api.ObjectModel;
import com.bigcloud.djomo.api.TemporalType;

final class FieldGenerator {
	private static final boolean IN_NATIVE_IMAGE = System.getProperty("org.graalvm.nativeimage.imagecode") != null;

	private static final ClassDesc CD_BEAN_FIELD = ClassDesc.of("com.bigcloud.djomo.object.BeanField");
	private static final ClassDesc CD_VISITOR = ClassDesc.of("com.bigcloud.djomo.api.Visitor");
	private static final ClassDesc CD_PARSER = ClassDesc.of("com.bigcloud.djomo.api.Parser");
	private static final ClassDesc CD_MODEL = ClassDesc.of("com.bigcloud.djomo.api.Model");
	private static final ClassDesc CD_OBJECT_MODEL = ClassDesc.of("com.bigcloud.djomo.api.ObjectModel");
	private static final ClassDesc CD_LIST_MODEL = ClassDesc.of("com.bigcloud.djomo.api.ListModel");
	private static final ClassDesc CD_TEMPORAL_TYPE = ClassDesc.of("com.bigcloud.djomo.api.TemporalType");
	private static final ClassDesc CD_TEMPORAL_ACCESSOR = ClassDesc.of("java.time.temporal.TemporalAccessor");
	private static final ClassDesc CD_UUID = ClassDesc.of("java.util.UUID");
	private static final ClassDesc CD_CHAR_SEQUENCE = ClassDesc.of("java.lang.CharSequence");
	private static final ClassDesc CD_FIELD = ClassDesc.of("com.bigcloud.djomo.api.Field");
	private static final ClassDesc CD_THROWABLE = ClassDesc.of("java.lang.Throwable");
	private static final ClassDesc CD_GET_EX = ClassDesc.of("com.bigcloud.djomo.error.GetFieldException");
	private static final ClassDesc CD_SET_EX = ClassDesc.of("com.bigcloud.djomo.error.SetFieldException");
	private static final ClassDesc CD_ANNOTATION_ARRAY = Annotation[].class.describeConstable().orElseThrow();

	private static final MethodTypeDesc MTD_SUPER_INIT = MethodTypeDesc.of(
			ConstantDescs.CD_void, ConstantDescs.CD_String, ConstantDescs.CD_Object, CD_MODEL, CD_ANNOTATION_ARRAY);
	private static final MethodTypeDesc MTD_PUB_INIT = MethodTypeDesc.of(
			ConstantDescs.CD_void, ConstantDescs.CD_String, CD_MODEL, CD_ANNOTATION_ARRAY);
	private static final MethodTypeDesc MTD_VISIT = MethodTypeDesc.of(
			ConstantDescs.CD_void, ConstantDescs.CD_Object, CD_VISITOR);
	private static final MethodTypeDesc MTD_PARSE = MethodTypeDesc.of(
			ConstantDescs.CD_void, ConstantDescs.CD_Object, CD_PARSER);
	private static final MethodTypeDesc MTD_GET = MethodTypeDesc.of(
			ConstantDescs.CD_Object, ConstantDescs.CD_Object);
	private static final MethodTypeDesc MTD_SET = MethodTypeDesc.of(
			ConstantDescs.CD_void, ConstantDescs.CD_Object, ConstantDescs.CD_Object);
	private static final MethodTypeDesc MTD_REKEY = MethodTypeDesc.of(
			CD_FIELD, ConstantDescs.CD_Object);

	private FieldGenerator() {
	}

	static BeanField tryGenerate(
			MethodHandles.Lookup lookup,
			Class<?> sourceClass,
			Class<?> destClass,
			Method getter,
			Field publicField,
			Method setter,
			String name,
			Model model,
			Annotation[] annotations) {
		if (IN_NATIVE_IMAGE || lookup == null || destClass == null || destClass.isHidden() || destClass.isArray()) {
			return null;
		}
		if (getter == null && publicField == null) {
			return null; // Write-only FilterField case handled by BeanField.Builder
		}

		try {
			MethodHandles.Lookup targetLookup = LookupUtil.defineLookup(lookup, sourceClass, destClass, getter,
					publicField, setter);
			if (targetLookup == null) {
				return null;
			}
			Class<?> fieldType = model.getType();
			ClassDesc sourceDesc = sourceClass.describeConstable().orElse(null);
			ClassDesc destDesc = destClass.describeConstable().orElse(null);
			ClassDesc typeDesc = fieldType.describeConstable().orElse(null);
			Class<?> writeType = setter != null ? setter.getParameterTypes()[0]
					: publicField != null ? publicField.getType() : fieldType;
			ClassDesc writeDesc = writeType.describeConstable().orElse(null);
			if (destClass == null || typeDesc == null || sourceDesc == null) {
				return null;
			}

			// Generated classes reference modeled types by binary name, resolved
			// through the loader that defines the hidden class (the lookup's
			// class's loader - typically this generator's own loader, since the
			// DJOMO_LOOKUP fallback is the common path). A type defined by a
			// child or sibling loader is a distinct, incompatible class at
			// runtime: name resolution would silently bind to whatever the
			// defining loader sees (possibly an unrelated same-named class),
			// producing wrong-class instances or ClassCastException. Fall back
			// to the reflective path, compared by loader reference equality.
			ClassLoader definingLoader = targetLookup.lookupClass().getClassLoader();
			if (!resolvesByName(sourceClass, definingLoader)
					|| !resolvesByName(destClass, definingLoader)
					|| !resolvesByName(fieldType, definingLoader)
					|| !resolvesByName(writeType, definingLoader)) {
				return null;
			}

			String pkg = targetLookup.lookupClass().getPackageName();
			String genName = (pkg.isEmpty() ? "" : pkg + ".") + "DjomoField_"
					+ sanitize(sourceClass.getSimpleName() + "_" + name);
			ClassDesc genDesc = ClassDesc.of(genName);

			// A final public field with no setter method is not writable: the reflective
			// path builds a VarHandle-based mutator that throws UnsupportedOperationException
			// on set(). Fall back for this field so the generated class does not silently
			// drop writes where the reflective path throws.
			if (setter == null && publicField != null && Modifier.isFinal(publicField.getModifiers())) {
				return null;
			}

			boolean hasWriter = setter != null
					|| (publicField != null && !Modifier.isFinal(publicField.getModifiers()));
			boolean isTemporal = TemporalAccessor.class.isAssignableFrom(fieldType);

			byte[] bytes = ClassFile.of().build(genDesc, cb -> {
				cb.withSuperclass(CD_BEAN_FIELD);

				if (isTemporal) {
					cb.withField("temporalType", CD_TEMPORAL_TYPE, ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL);
				}

				// Public constructor: (String name, Model model, Annotation[] annotations)
				cb.withMethodBody(ConstantDescs.INIT_NAME, MTD_PUB_INIT, ClassFile.ACC_PUBLIC, cob -> {
					cob.aload(0);
					cob.aload(1);
					cob.aload(2);
					cob.aload(3);
					cob.invokespecial(CD_BEAN_FIELD, ConstantDescs.INIT_NAME, MTD_PUB_INIT);
					if (isTemporal) {
						initTemporalType(cob, genDesc, 2);
					}
					cob.return_();
				});

				// Rekey constructor: (String name, Object key, Model model, Annotation[]
				// annotations)
				cb.withMethodBody(ConstantDescs.INIT_NAME, MTD_SUPER_INIT, ClassFile.ACC_PRIVATE, cob -> {
					cob.aload(0);
					cob.aload(1);
					cob.aload(2);
					cob.aload(3);
					cob.aload(4);
					cob.invokespecial(CD_BEAN_FIELD, ConstantDescs.INIT_NAME, MTD_SUPER_INIT);
					if (isTemporal) {
						initTemporalType(cob, genDesc, 3);
					}
					cob.return_();
				});

				// get(Object source)
				cb.withMethodBody("get", MTD_GET, ClassFile.ACC_PUBLIC, cob -> {
					cob.trying(tryBlock -> {
						tryBlock.aload(1);
						tryBlock.checkcast(sourceDesc);
						emitReadMember(tryBlock, sourceDesc, typeDesc, fieldType, getter, publicField);
						emitBox(tryBlock, fieldType);
						tryBlock.areturn();
					}, catchBuilder -> catchBuilder.catching(CD_THROWABLE, catchBlock -> {
						catchBlock.astore(2);
						catchBlock.aload(0);
						catchBlock.aload(1);
						catchBlock.aload(2);
						catchBlock.invokevirtual(CD_BEAN_FIELD, "createGetException",
								MethodTypeDesc.of(CD_GET_EX, ConstantDescs.CD_Object, CD_THROWABLE));
						catchBlock.athrow();
					}));
				});

				// set(Object receiver, Object value)
				if (hasWriter) {
					cb.withMethodBody("set", MTD_SET, ClassFile.ACC_PUBLIC, cob -> {
						cob.trying(tryBlock -> {
							tryBlock.aload(1);
							tryBlock.checkcast(destDesc);
							tryBlock.aload(2);
							emitUnboxOrCast(tryBlock, writeType, writeDesc);
							emitWriteMember(tryBlock, destDesc, typeDesc, setter, publicField);
							tryBlock.return_();
						}, catchBuilder -> catchBuilder.catching(CD_THROWABLE, catchBlock -> {
							catchBlock.astore(3);
							catchBlock.aload(0);
							catchBlock.aload(1);
							catchBlock.aload(2);
							catchBlock.aload(3);
							catchBlock.invokevirtual(CD_BEAN_FIELD, "createSetException",
									MethodTypeDesc.of(CD_SET_EX, ConstantDescs.CD_Object, ConstantDescs.CD_Object,
											CD_THROWABLE));
							catchBlock.athrow();
						}));
					});
				}

				// visit(Object source, Visitor visitor)
				cb.withMethodBody("visit", MTD_VISIT, ClassFile.ACC_PUBLIC, cob -> {
					// Only the member read is wrapped, mirroring BeanField.visit which
					// propagates Visitor exceptions unwrapped. Keeping the visitor calls
					// outside the try preserves identical exception behavior across the
					// generated and reflective paths.
					cob.trying(tryBlock -> {
						tryBlock.aload(1);
						tryBlock.checkcast(sourceDesc);
						emitReadMember(tryBlock, sourceDesc, typeDesc, fieldType, getter, publicField);
						storeLocal(tryBlock, fieldType, 3);
					}, catchBuilder -> catchBuilder.catching(CD_THROWABLE, catchBlock -> {
						catchBlock.astore(3);
						catchBlock.aload(0);
						catchBlock.aload(1);
						catchBlock.aload(3);
						catchBlock.invokevirtual(CD_BEAN_FIELD, "createGetException",
								MethodTypeDesc.of(CD_GET_EX, ConstantDescs.CD_Object, CD_THROWABLE));
						catchBlock.athrow();
					}));

					cob.aload(2);
					cob.aload(0);
					cob.getfield(CD_BEAN_FIELD, "wkey", ConstantDescs.CD_Object);
					cob.invokeinterface(CD_VISITOR, "visitObjectField",
							MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_Object));

					emitVisitValue(cob, fieldType, 3);
					cob.return_();
				});

				// parse(Object dest, Parser parser)
				if (hasWriter) {
					cb.withMethodBody("parse", MTD_PARSE, ClassFile.ACC_PUBLIC, cob -> {
						emitParseValue(cob, genDesc, fieldType, typeDesc, writeType, writeDesc, model, 3);
						cob.trying(tryBlock -> {
							tryBlock.aload(1);
							tryBlock.checkcast(destDesc);
							loadLocal(tryBlock, fieldType, 3);
							emitWriteMember(tryBlock, destDesc, typeDesc, setter, publicField);
							tryBlock.return_();
						}, catchBuilder -> catchBuilder.catching(CD_THROWABLE, catchBlock -> {
							int errSlot = (fieldType == long.class || fieldType == double.class) ? 5 : 4;
							catchBlock.astore(errSlot);
							catchBlock.aload(0);
							catchBlock.aload(1);
							loadLocal(catchBlock, fieldType, 3);
							emitBox(catchBlock, fieldType);
							catchBlock.aload(errSlot);
							catchBlock.invokevirtual(CD_BEAN_FIELD, "createSetException",
									MethodTypeDesc.of(CD_SET_EX, ConstantDescs.CD_Object, ConstantDescs.CD_Object,
											CD_THROWABLE));
							catchBlock.athrow();
						}));
					});
				}

				// rekey(Object newKey)
				cb.withMethodBody("rekey", MTD_REKEY, ClassFile.ACC_PUBLIC, cob -> {
					cob.new_(genDesc);
					cob.dup();
					cob.aload(0);
					cob.getfield(CD_BEAN_FIELD, "name", ConstantDescs.CD_String);
					cob.aload(1);
					cob.aload(0);
					cob.getfield(CD_BEAN_FIELD, "model", CD_MODEL);
					cob.aload(0);
					cob.getfield(CD_BEAN_FIELD, "annotations", CD_ANNOTATION_ARRAY);
					cob.invokespecial(genDesc, ConstantDescs.INIT_NAME, MTD_SUPER_INIT);
					cob.areturn();
				});
			});

			MethodHandles.Lookup hidden = targetLookup.defineHiddenClass(bytes, true);
			return (BeanField) hidden.findConstructor(
					hidden.lookupClass(),
					MethodType.methodType(void.class, String.class, Model.class, Annotation[].class))
					.invoke(name, model, annotations);
		} catch (Throwable ignored) {
			// Fall back cleanly on un-opened JPMS modules or non-accessible types
			return null;
		}
	}

	/**
	 * True when {@code referenced} resolves by binary name through
	 * {@code defining}: bootstrap and primitive types (null loader) and types
	 * defined by an ancestor loader resolve to the same Class through normal
	 * delegation, while types defined by a child or sibling loader resolve to
	 * a different, incompatible Class.
	 */
	private static boolean resolvesByName(Class<?> referenced, ClassLoader defining) {
		if (referenced == null) {
			return false;
		}
		ClassLoader loader = referenced.getClassLoader();
		if (loader == null) {
			return true;
		}
		for (ClassLoader l = defining; l != null; l = l.getParent()) {
			if (l == loader) {
				return true;
			}
		}
		return false;
	}

	private static void initTemporalType(CodeBuilder cob, ClassDesc genDesc, int modelSlot) {
		cob.aload(0);
		cob.aload(modelSlot);
		cob.invokeinterface(CD_MODEL, "getType", MethodTypeDesc.of(ConstantDescs.CD_Class));
		cob.invokestatic(CD_TEMPORAL_TYPE, "typeOf",
				MethodTypeDesc.of(CD_TEMPORAL_TYPE, ConstantDescs.CD_Class), true);
		cob.putfield(genDesc, "temporalType", CD_TEMPORAL_TYPE);
	}

	private static void emitReadMember(CodeBuilder cob, ClassDesc ownerDesc, ClassDesc typeDesc, Class<?> fieldType,
			Method getter, Field field) {
		Class<?> rawType;
		if (getter != null) {
			emitInvoke(cob, ownerDesc, getter);
			rawType = getter.getReturnType();
		} else {
			rawType = field.getType();
			cob.getfield(ownerDesc, field.getName(), rawType.describeConstable().orElseThrow());
		}
		if (!fieldType.isPrimitive() && rawType == Object.class && fieldType != Object.class) {
			cob.checkcast(typeDesc);
		}
	}

	private static void emitWriteMember(CodeBuilder cob, ClassDesc ownerDesc, ClassDesc typeDesc, Method setter,
			Field field) {
		if (setter != null) {
			emitInvoke(cob, ownerDesc, setter);
		} else {
			Class<?> rawType = field.getType();
			cob.putfield(ownerDesc, field.getName(), rawType.describeConstable().orElseThrow());
		}
	}

	private static void emitInvoke(CodeBuilder cob, ClassDesc ownerDesc, Method m) {
		MethodTypeDesc mtd = MethodTypeDesc.of(
				m.getReturnType().describeConstable().orElseThrow(),
				Arrays.stream(m.getParameterTypes())
						.map(c -> c.describeConstable().orElseThrow())
						.toArray(ClassDesc[]::new));
		if (m.getDeclaringClass().isInterface()) {
			cob.invokeinterface(ownerDesc, m.getName(), mtd);
		} else {
			cob.invokevirtual(ownerDesc, m.getName(), mtd);
		}
		if (m.getReturnType() != void.class && m.getParameterCount() == 1) {
			cob.pop();
		}
	}

	private static void emitVisitValue(CodeBuilder cob, Class<?> fieldType, int valSlot) {
		if (fieldType == int.class) {
			cob.aload(2);
			cob.iload(valSlot);
			cob.invokeinterface(CD_VISITOR, "visitInt", MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_int));
		} else if (fieldType == long.class) {
			cob.aload(2);
			cob.lload(valSlot);
			cob.invokeinterface(CD_VISITOR, "visitLong",
					MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_long));
		} else if (fieldType == double.class) {
			cob.aload(2);
			cob.dload(valSlot);
			cob.invokeinterface(CD_VISITOR, "visitDouble",
					MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_double));
		} else if (fieldType == float.class) {
			cob.aload(2);
			cob.fload(valSlot);
			cob.invokeinterface(CD_VISITOR, "visitFloat",
					MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_float));
		} else if (fieldType == boolean.class) {
			cob.aload(2);
			cob.iload(valSlot);
			cob.invokeinterface(CD_VISITOR, "visitBoolean",
					MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_boolean));
		} else if (fieldType == String.class) {
			cob.aload(valSlot);
			cob.ifThenElse(Opcode.IFNONNULL,
					b -> {
						b.aload(2);
						b.aload(valSlot);
						b.invokeinterface(CD_VISITOR, "visitString",
								MethodTypeDesc.of(ConstantDescs.CD_void, CD_CHAR_SEQUENCE));
					},
					b -> {
						b.aload(2);
						b.invokeinterface(CD_VISITOR, "visitNull", MethodTypeDesc.of(ConstantDescs.CD_void));
					});
		} else if (TemporalAccessor.class.isAssignableFrom(fieldType)) {
			cob.aload(valSlot);
			cob.ifThenElse(Opcode.IFNONNULL,
					b -> {
						b.aload(2);
						b.aload(valSlot);
						b.invokeinterface(CD_VISITOR, "visitTemporal",
								MethodTypeDesc.of(ConstantDescs.CD_void, CD_TEMPORAL_ACCESSOR));
					},
					b -> {
						b.aload(2);
						b.invokeinterface(CD_VISITOR, "visitNull", MethodTypeDesc.of(ConstantDescs.CD_void));
					});
		} else if (UUID.class.isAssignableFrom(fieldType)) {
			cob.aload(valSlot);
			cob.ifThenElse(Opcode.IFNONNULL,
					b -> {
						b.aload(2);
						b.aload(valSlot);
						b.invokeinterface(CD_VISITOR, "visitUUID", MethodTypeDesc.of(ConstantDescs.CD_void, CD_UUID));
					},
					b -> {
						b.aload(2);
						b.invokeinterface(CD_VISITOR, "visitNull", MethodTypeDesc.of(ConstantDescs.CD_void));
					});
		} else {
			cob.aload(0);
			cob.getfield(CD_BEAN_FIELD, "model", CD_MODEL);
			loadLocal(cob, fieldType, valSlot);
			emitBox(cob, fieldType);
			cob.aload(2);
			cob.invokeinterface(CD_MODEL, "tryVisit",
					MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_Object, CD_VISITOR));
		}
	}

	private static void emitParseValue(CodeBuilder cob, ClassDesc genDesc, Class<?> fieldType, ClassDesc typeDesc,
			Class<?> writeType, ClassDesc writeDesc, Model model, int slot) {
		if (fieldType == int.class) {
			cob.aload(2);
			cob.invokeinterface(CD_PARSER, "parseInt", MethodTypeDesc.of(ConstantDescs.CD_int));
			cob.istore(slot);
		} else if (fieldType == long.class) {
			cob.aload(2);
			cob.invokeinterface(CD_PARSER, "parseLong", MethodTypeDesc.of(ConstantDescs.CD_long));
			cob.lstore(slot);
		} else if (fieldType == double.class) {
			cob.aload(2);
			cob.invokeinterface(CD_PARSER, "parseDouble", MethodTypeDesc.of(ConstantDescs.CD_double));
			cob.dstore(slot);
		} else if (fieldType == float.class) {
			cob.aload(2);
			cob.invokeinterface(CD_PARSER, "parseFloat", MethodTypeDesc.of(ConstantDescs.CD_float));
			cob.fstore(slot);
		} else if (fieldType == boolean.class) {
			cob.aload(2);
			cob.invokeinterface(CD_PARSER, "parseBoolean", MethodTypeDesc.of(ConstantDescs.CD_boolean));
			cob.istore(slot);
		} else if (fieldType == String.class) {
			cob.aload(2);
			cob.invokeinterface(CD_PARSER, "parseString", MethodTypeDesc.of(CD_CHAR_SEQUENCE));
			cob.dup();
			cob.ifThenElse(Opcode.IFNONNULL,
					b -> b.invokeinterface(CD_CHAR_SEQUENCE, "toString", MethodTypeDesc.of(ConstantDescs.CD_String)),
					b -> {
						b.pop();
						b.aconst_null();
					});
			cob.astore(slot);
		} else if (TemporalAccessor.class.isAssignableFrom(fieldType)) {
			cob.aload(2);
			cob.aload(0);
			cob.getfield(genDesc, "temporalType", CD_TEMPORAL_TYPE);
			cob.invokeinterface(CD_PARSER, "parseTemporal", MethodTypeDesc.of(CD_TEMPORAL_ACCESSOR, CD_TEMPORAL_TYPE));
			if (writeType != Object.class)
				cob.checkcast(writeDesc);
			cob.astore(slot);
		} else if (UUID.class.isAssignableFrom(fieldType)) {
			cob.aload(2);
			cob.invokeinterface(CD_PARSER, "parseUUID", MethodTypeDesc.of(CD_UUID));
			cob.astore(slot);
		} else if (model instanceof ObjectModel<?>) {
			cob.aload(2);
			cob.aload(0);
			cob.getfield(CD_BEAN_FIELD, "model", CD_MODEL);
			cob.checkcast(CD_OBJECT_MODEL);
			cob.invokeinterface(CD_PARSER, "parseObject", MethodTypeDesc.of(ConstantDescs.CD_Object, CD_OBJECT_MODEL));
			if (fieldType != Object.class)
				cob.checkcast(writeDesc);
			cob.astore(slot);
		} else if (model instanceof ListModel<?>) {
			cob.aload(2);
			cob.aload(0);
			cob.getfield(CD_BEAN_FIELD, "model", CD_MODEL);
			cob.checkcast(CD_LIST_MODEL);
			cob.invokeinterface(CD_PARSER, "parseList", MethodTypeDesc.of(ConstantDescs.CD_Object, CD_LIST_MODEL));
			if (fieldType != Object.class)
				cob.checkcast(writeDesc);
			cob.astore(slot);
		} else {
			cob.aload(2);
			cob.aload(0);
			cob.getfield(CD_BEAN_FIELD, "model", CD_MODEL);
			cob.invokeinterface(CD_PARSER, "parse", MethodTypeDesc.of(ConstantDescs.CD_Object, CD_MODEL));
			emitUnboxOrCast(cob, writeType, writeDesc);
			storeLocal(cob, fieldType, slot);
		}
	}

	private static int storeLocal(CodeBuilder cob, Class<?> type, int slot) {
		if (type == int.class || type == boolean.class || type == byte.class || type == short.class
				|| type == char.class)
			cob.istore(slot);
		else if (type == long.class)
			cob.lstore(slot);
		else if (type == double.class)
			cob.dstore(slot);
		else if (type == float.class)
			cob.fstore(slot);
		else
			cob.astore(slot);
		return slot;
	}

	private static void loadLocal(CodeBuilder cob, Class<?> type, int slot) {
		if (type == int.class || type == boolean.class || type == byte.class || type == short.class
				|| type == char.class)
			cob.iload(slot);
		else if (type == long.class)
			cob.lload(slot);
		else if (type == double.class)
			cob.dload(slot);
		else if (type == float.class)
			cob.fload(slot);
		else
			cob.aload(slot);
	}

	private static void emitBox(CodeBuilder cob, Class<?> type) {
		if (type == int.class)
			cob.invokestatic(ConstantDescs.CD_Integer, "valueOf",
					MethodTypeDesc.of(ConstantDescs.CD_Integer, ConstantDescs.CD_int));
		else if (type == long.class)
			cob.invokestatic(ConstantDescs.CD_Long, "valueOf",
					MethodTypeDesc.of(ConstantDescs.CD_Long, ConstantDescs.CD_long));
		else if (type == double.class)
			cob.invokestatic(ConstantDescs.CD_Double, "valueOf",
					MethodTypeDesc.of(ConstantDescs.CD_Double, ConstantDescs.CD_double));
		else if (type == float.class)
			cob.invokestatic(ConstantDescs.CD_Float, "valueOf",
					MethodTypeDesc.of(ConstantDescs.CD_Float, ConstantDescs.CD_float));
		else if (type == boolean.class)
			cob.invokestatic(ConstantDescs.CD_Boolean, "valueOf",
					MethodTypeDesc.of(ConstantDescs.CD_Boolean, ConstantDescs.CD_boolean));
		else if (type == byte.class)
			cob.invokestatic(ConstantDescs.CD_Byte, "valueOf",
					MethodTypeDesc.of(ConstantDescs.CD_Byte, ConstantDescs.CD_byte));
		else if (type == short.class)
			cob.invokestatic(ConstantDescs.CD_Short, "valueOf",
					MethodTypeDesc.of(ConstantDescs.CD_Short, ConstantDescs.CD_short));
		else if (type == char.class)
			cob.invokestatic(ConstantDescs.CD_Character, "valueOf",
					MethodTypeDesc.of(ConstantDescs.CD_Character, ConstantDescs.CD_char));
	}

	private static void emitUnboxOrCast(CodeBuilder cob, Class<?> type, ClassDesc typeDesc) {
		if (type == int.class) {
			cob.checkcast(ConstantDescs.CD_Number);
			cob.invokevirtual(ConstantDescs.CD_Number, "intValue", MethodTypeDesc.of(ConstantDescs.CD_int));
		} else if (type == long.class) {
			cob.checkcast(ConstantDescs.CD_Number);
			cob.invokevirtual(ConstantDescs.CD_Number, "longValue", MethodTypeDesc.of(ConstantDescs.CD_long));
		} else if (type == double.class) {
			cob.checkcast(ConstantDescs.CD_Number);
			cob.invokevirtual(ConstantDescs.CD_Number, "doubleValue", MethodTypeDesc.of(ConstantDescs.CD_double));
		} else if (type == float.class) {
			cob.checkcast(ConstantDescs.CD_Number);
			cob.invokevirtual(ConstantDescs.CD_Number, "floatValue", MethodTypeDesc.of(ConstantDescs.CD_float));
		} else if (type == boolean.class) {
			cob.checkcast(ConstantDescs.CD_Boolean);
			cob.invokevirtual(ConstantDescs.CD_Boolean, "booleanValue", MethodTypeDesc.of(ConstantDescs.CD_boolean));
		} else if (type == byte.class) {
			cob.checkcast(ConstantDescs.CD_Number);
			cob.invokevirtual(ConstantDescs.CD_Number, "byteValue", MethodTypeDesc.of(ConstantDescs.CD_byte));
		} else if (type == short.class) {
			cob.checkcast(ConstantDescs.CD_Number);
			cob.invokevirtual(ConstantDescs.CD_Number, "shortValue", MethodTypeDesc.of(ConstantDescs.CD_short));
		} else if (type == char.class) {
			cob.checkcast(ConstantDescs.CD_Character);
			cob.invokevirtual(ConstantDescs.CD_Character, "charValue", MethodTypeDesc.of(ConstantDescs.CD_char));
		} else if (type != Object.class) {
			cob.checkcast(typeDesc);
		}
	}

	private static String sanitize(String name) {
		return name.replaceAll("[^a-zA-Z0-9_$]", "_");
	}
}