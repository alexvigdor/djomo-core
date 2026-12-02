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
package com.bigcloud.djomo.api;

/**
 * Determine the behavior of the json printer when encountering NaN or Infinite
 * floating point values, which have no standard representation in JSON. Both
 * String and Token representations are supported when parsing. Bare tokens are
 * commonly supported in java and python libraries, but strict JSON parsers may
 * reject them.
 * 
 * Default behavior is strict, throwing an exception; configure a Json or
 * JsonWriter with a different policy depending on interoperability
 * requirements.
 * 
 * @author Alex Vigdor
 *
 */
public enum NanOutputPolicy {
	/**
	 * Take the same approach as javascript json serialization - drop NaN values and
	 * output null
	 */
	NAN_AS_NULL {
		@Override
		public String applyFloat(float val) {
			return NULL_TOKEN;
		}

		@Override
		public String applyDouble(double val) {
			return NULL_TOKEN;
		}
	},
	/*
	 * Output quoted "NaN" strings in place of numeric primitives; more strictly
	 * JSON-compliant, but not widely supported
	 */
	NAN_AS_STRING {
		@Override
		public String applyFloat(float val) {
			if (Float.isInfinite(val)) {
				if (val == Float.NEGATIVE_INFINITY) {
					return NEGATIVE_INFINITY_STRING;
				}
				return INFINITY_STRING;
			}
			return NAN_STRING;
		}

		@Override
		public String applyDouble(double val) {
			if (Double.isInfinite(val)) {
				if (val == Double.NEGATIVE_INFINITY) {
					return NEGATIVE_INFINITY_STRING;
				}
				return INFINITY_STRING;
			}
			return NAN_STRING;
		}
	},
	/**
	 * Output bare NaN tokens, commonly supported for interoperability with java and
	 * python toolchains
	 */
	NAN_AS_TOKEN {
		@Override
		public String applyFloat(float val) {
			if (Float.isInfinite(val)) {
				if (val == Float.NEGATIVE_INFINITY) {
					return NEGATIVE_INFINITY_TOKEN;
				}
				return INFINITY_TOKEN;
			}
			return NAN_TOKEN;
		}

		@Override
		public String applyDouble(double val) {
			if (Double.isInfinite(val)) {
				if (val == Double.NEGATIVE_INFINITY) {
					return NEGATIVE_INFINITY_TOKEN;
				}
				return INFINITY_TOKEN;
			}
			return NAN_TOKEN;
		}
	},
	/**
	 * Default strict policy; configure another policy if your data legitimately
	 * needs to transmit NaN or Infinity.
	 */
	NAN_THROWS {
		@Override
		public String applyFloat(float val) {
			throw new IllegalArgumentException(
					"Cannot serialize non-finite numbers to JSON: " + NAN_AS_STRING.applyFloat(val));
		}

		@Override
		public String applyDouble(double val) {
			throw new IllegalArgumentException(
					"Cannot serialize non-finite numbers to JSON: " + NAN_AS_STRING.applyDouble(val));
		}
	};

	public static final String NULL_TOKEN = "null";
	public static final String INFINITY_TOKEN = "Infinity";
	public static final String NEGATIVE_INFINITY_TOKEN = "-" + INFINITY_TOKEN;
	public static final String NAN_TOKEN = "NaN";
	public static final String INFINITY_STRING = enquote(INFINITY_TOKEN);
	public static final String NEGATIVE_INFINITY_STRING = enquote(NEGATIVE_INFINITY_TOKEN);
	public static final String NAN_STRING = enquote(NAN_TOKEN);

	private static String enquote(String str) {
		return "\"" + str + "\"";
	}

	public abstract String applyFloat(float val);

	public abstract String applyDouble(double val);
}
