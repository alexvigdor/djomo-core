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
package com.bigcloud.djomo.simple;

import java.lang.reflect.Type;
import java.math.BigInteger;

import com.bigcloud.djomo.api.ModelContext;
import com.bigcloud.djomo.api.Parser;
import com.bigcloud.djomo.api.Visitor;
import com.bigcloud.djomo.base.BaseModel;
import com.bigcloud.djomo.error.ModelException;

/**
 * Model for {@link BigInteger}, parsed and visited through the dedicated
 * {@link com.bigcloud.djomo.api.Parser#parseBigInteger()} and
 * {@link com.bigcloud.djomo.api.Visitor#visitBigInteger(java.math.BigInteger)}
 * lanes, which support bare numeric tokens as well as quoted strings.
 */
public class BigIntegerModel extends BaseModel<BigInteger> {

	public BigIntegerModel(Type type, ModelContext context) {
		super(type, context);
	}

	@Override
	public BigInteger parse(Parser parser) {
		return parser.parseBigInteger();
	}

	@Override
	public void visit(BigInteger obj, Visitor visitor) {
		visitor.visitBigInteger(obj);
	}

	@Override
	public BigInteger convert(Object o) {
		if (o == null) {
			return null;
		}
		if (o instanceof BigInteger bi) {
			return bi;
		}
		try {
			String p = getParseable(o);
			return new BigInteger(p);
		} catch (Throwable e) {
			throw new ModelException("Error converting " + o + " to " + type.getTypeName(), e);
		}
	}
}