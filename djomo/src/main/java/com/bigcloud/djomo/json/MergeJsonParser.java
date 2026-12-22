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
package com.bigcloud.djomo.json;

import java.io.Reader;

import com.bigcloud.djomo.Models;
import com.bigcloud.djomo.api.Field;
import com.bigcloud.djomo.api.ListModel;
import com.bigcloud.djomo.api.ObjectModel;
import com.bigcloud.djomo.api.ParserFilterFactory;
import com.bigcloud.djomo.api.config.JsonParserConfig;

/**
 * A {@link JsonParser} that merges parsed JSON into an existing destination
 * object, populating it in place rather than constructing new instances.  Used
 * by the {@link com.bigcloud.djomo.Json} read overloads accepting a
 * destination object.
 */
public class MergeJsonParser extends JsonParser {
	public MergeJsonParser(Models context, Reader input, JsonParserConfig config, Object destination,
			ParserFilterFactory... filters) {
		super(context, input, config, filters);
		this.mergeDestination = destination;
	}

	protected Object object;
	protected Object mergeDestination;
	protected Object list;
	
	public MergeJsonParser setMergeDestination(Object destination) {
		this.mergeDestination = destination;
		return this;
	}

	@Override
	protected Object objectMaker(ObjectModel definition) {
		if (object != null) {
			return definition.maker(object);
		}
		return definition.maker();
	}

	@Override
	protected Object listMaker(ListModel definition) {
		if (list != null) {
			var maker = definition.maker(list);
			list = null;
			return maker;
		}
		return definition.maker();
	}

	@Override
	public <T> Field parseObjectField(ObjectModel<T> model, CharSequence field) {
		Field f = super.parseObjectField(model, field);
		Object o = object;
		if (f == null || o == null) {
			mergeDestination = null;
		} else {
			mergeDestination = f.get(o);
		}
		return f;
	}

	@Override
	public <T> T parseList(ListModel<T> definition) {
		var ls = list;
		list = mergeDestination;
		mergeDestination = null;
		var pl = super.parseList(definition);
		list = ls;
		return pl;
	}

	@Override
	public <T> T parseObject(ObjectModel<T> definition) {
		var ro = object;
		object = mergeDestination;
		mergeDestination = null;
		var po = super.parseObject(definition);
		object = ro;
		return po;
	}

}