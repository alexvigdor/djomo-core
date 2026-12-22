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
package com.bigcloud.djomo.api;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.temporal.TemporalAccessor;
import java.util.UUID;

import com.bigcloud.djomo.Models;
/**
 * Interface for object parsers; the interface is source agnostic, it could be parsing from a binary or character stream, or from an already existing object model.
 * 
 * @author Alex Vigdor
 *
 */
public interface Parser {
	/**
	 * Parse a value of unknown type from the source; callers that know the
	 * expected type should use {@link #parse(Model)} or one of the typed parse
	 * methods, which carry a generic type parameter in the same style as the
	 * visit methods on {@link Visitor}.
	 */
	Object parse();
	<T> T parse(Model<T> model);
	<T> T parseObject(ObjectModel<T> model);
	<T> Field parseObjectField(ObjectModel<T> model, CharSequence field);
	<T> T parseList(ListModel<T> model);
	<T extends TemporalAccessor> T parseTemporal(TemporalType<T> type);
	void parseListItem();
	int parseInt();
	long parseLong();
	float parseFloat();
	double parseDouble();
	boolean parseBoolean();
	/**
	 * Parses a JSON string.
	 *
	 * <p>
	 * <b>Warning:</b> the returned {@link CharSequence} may be backed by a pooled,
	 * reusable scratch buffer and is only guaranteed to be valid while this parser is
	 * open and in use. A consumer that needs to retain the value (for example a model
	 * constructor that stores the returned {@link CharSequence}) must copy it, such as
	 * via {@link CharSequence#toString()}. Implementations that do not parse from a
	 * shared buffer (for example parsers over pre-existing objects) are exempt.
	 * </p>
	 */
	CharSequence parseString();
	/**
	 * Parses a {@link BigInteger} at full precision, from either a quoted string or
	 * an unquoted numeric token.
	 */
	BigInteger parseBigInteger();
	/**
	 * Parses a {@link BigDecimal} at full precision, from either a quoted string or
	 * an unquoted numeric token.
	 */
	BigDecimal parseBigDecimal();
	UUID parseUUID();
	boolean parseNull();
	Models models();
}
