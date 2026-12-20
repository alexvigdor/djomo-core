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
package com.bigcloud.djomo.test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.temporal.TemporalAccessor;
import java.util.UUID;

import org.testng.Assert;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.Models;
import com.bigcloud.djomo.api.Field;
import com.bigcloud.djomo.api.ListModel;
import com.bigcloud.djomo.api.Model;
import com.bigcloud.djomo.api.ObjectModel;
import com.bigcloud.djomo.error.SetFieldException;

/**
 * Parity tests for the JDK 24+ dynamic field class generator
 * (com.bigcloud.djomo.object.FieldGenerator, JEP 416 class-file API).
 *
 * Each behavior is asserted for an identical pair of bean shapes: one public
 * (eligible for the generated path when running on JDK 24+ from the
 * multi-release jar) and one package-private (forces the reflective fallback,
 * since the generator requires public source classes). The generated path must
 * remain observationally equivalent to the reflective path.
 *
 * These tests run in both the surefire (classpath, reflective stub) and
 * failsafe (MRJAR, generator active) environments; assertions that only apply
 * to one environment are guarded accordingly.
 */
public class FieldGeneratorParityTest {

	// public shape: generation-eligible on JDK 24+ under the MRJAR
	public static class PubBean {
		public String name;
		public int count;
		public final int fixed = 7;
		private String secret;

		public String getSecret() {
			return secret;
		}

		public void setSecret(String secret) {
			this.secret = secret;
		}

		public String getComputed() {
			return "computed";
		}
	}

	// identical shape, package-private: forces the reflective fallback
	static class PrivBean {
		public String name;
		public int count;
		public final int fixed = 7;
		private String secret;

		public String getSecret() {
			return secret;
		}

		public void setSecret(String secret) {
			this.secret = secret;
		}

		public String getComputed() {
			return "computed";
		}
	}

	static Field field(Models models, Class<?> type, String key) {
		ObjectModel<?> model = (ObjectModel<?>) models.get(type);
		for (Field f : model.fields()) {
			if (key.equals(String.valueOf(f.key()))) {
				return f;
			}
		}
		throw new IllegalStateException("field not found: " + key + " on " + type);
	}

	/** Visitor that throws from every method; used to check exception propagation. */
	static class BoomVisitor implements com.bigcloud.djomo.api.Visitor {
		public void visitNull() { throw new IllegalStateException("boom"); }
		public <T> void visitList(T list, ListModel<T> model) { throw new IllegalStateException("boom"); }
		public void visitListItem() { throw new IllegalStateException("boom"); }
		public <T> void visitObject(T object, ObjectModel<T> model) { throw new IllegalStateException("boom"); }
		public void visitObjectField(Object name) { throw new IllegalStateException("boom"); }
		public <T> void visit(T object, Model<T> model) { throw new IllegalStateException("boom"); }
		public <T extends TemporalAccessor> void visitTemporal(T time) { throw new IllegalStateException("boom"); }
		public void visit(Object obj) { throw new IllegalStateException("boom"); }
		public void visitInt(int value) { throw new IllegalStateException("boom"); }
		public void visitLong(long value) { throw new IllegalStateException("boom"); }
		public void visitFloat(float value) { throw new IllegalStateException("boom"); }
		public void visitDouble(double value) { throw new IllegalStateException("boom"); }
		public void visitBoolean(boolean value) { throw new IllegalStateException("boom"); }
		public void visitString(CharSequence value) { throw new IllegalStateException("boom"); }
		public void visitBigInteger(BigInteger value) { throw new IllegalStateException("boom"); }
		public void visitBigDecimal(BigDecimal value) { throw new IllegalStateException("boom"); }
		public void visitUUID(UUID value) { throw new IllegalStateException("boom"); }
		public Models models() { return new Models(); }
	}

	/**
	 * A final public field with no setter method must reject writes identically
	 * on both paths: SetFieldException caused by UnsupportedOperationException
	 * (VarHandle final-field rule). The generated path must not silently drop
	 * the write.
	 */
	@Test
	public void testFinalPublicFieldWriteParity() {
		Models models = new Models();
		assertFinalWriteRejected(models, new PubBean());
		assertFinalWriteRejected(models, new PrivBean());
	}

	static void assertFinalWriteRejected(Models models, Object bean) {
		Field f = field(models, bean.getClass(), "fixed");
		try {
			f.set(bean, 42);
			Assert.fail("expected SetFieldException writing final field on " + bean.getClass());
		} catch (SetFieldException e) {
			Assert.assertTrue(e.getCause() instanceof UnsupportedOperationException,
					"expected UnsupportedOperationException cause on " + bean.getClass()
							+ " but got " + (e.getCause() == null ? "null" : e.getCause().getClass()));
		}
	}

	/**
	 * Exceptions thrown by a Visitor during visit() must propagate unwrapped on
	 * both paths (the base BeanField.visit wraps only the member read, so
	 * visitor exceptions are raw). The generated visit() must not add wrapping.
	 */
	@Test
	public void testVisitorExceptionsPropagateUnwrapped() {
		Models models = new Models();
		assertVisitorThrowPropagates(models, new PubBean(), "name");
		assertVisitorThrowPropagates(models, new PrivBean(), "name");
		assertVisitorThrowPropagates(models, new PubBean(), "count");
		assertVisitorThrowPropagates(models, new PrivBean(), "count");
	}

	static void assertVisitorThrowPropagates(Models models, Object bean, String key) {
		Field f = field(models, bean.getClass(), key);
		try {
			f.visit(bean, new BoomVisitor());
			Assert.fail("expected visitor exception to propagate from " + bean.getClass() + "." + key);
		} catch (IllegalStateException e) {
			Assert.assertEquals(e.getMessage(), "boom");
			Assert.assertNull(e.getCause(), "visitor exception must not be wrapped on " + bean.getClass());
		}
	}

	/**
	 * Guard against silent fallback: when running on JDK 24+ with the djomo
	 * classes loaded from the multi-release jar (the failsafe environment),
	 * at least one field of a public bean must be a generated class. In other
	 * environments (pre-JDK 24, or surefire's class-directory run) the
	 * reflective stub is in effect and there is nothing to assert.
	 */
	@Test
	public void testGeneratedFieldsActiveUnderMrJar() {
		boolean fromJar = false;
		try {
			var location = Json.class.getProtectionDomain().getCodeSource().getLocation();
			fromJar = location != null && String.valueOf(location).endsWith(".jar");
		} catch (SecurityException ignored) {
		}
		if (Runtime.version().feature() < 24 || !fromJar) {
			return;
		}
		Models models = new Models();
		ObjectModel<?> model = (ObjectModel<?>) models.get(PubBean.class);
		boolean anyGenerated = false;
		for (Field f : model.fields()) {
			if (f.getClass().getSimpleName().contains("DjomoField")) {
				anyGenerated = true;
				break;
			}
		}
		Assert.assertTrue(anyGenerated,
				"expected generated field classes when running from MRJAR on JDK 24+");
	}
}