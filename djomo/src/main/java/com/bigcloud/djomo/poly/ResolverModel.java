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
package com.bigcloud.djomo.poly;

import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;

import com.bigcloud.djomo.Resolver;
import com.bigcloud.djomo.api.Model;
import com.bigcloud.djomo.api.ModelContext;
import com.bigcloud.djomo.api.Parser;
import com.bigcloud.djomo.api.Visitor;
import com.bigcloud.djomo.base.BaseModel;
import com.bigcloud.djomo.base.InstanceParser;

/**
 * A {@link com.bigcloud.djomo.base.BaseModel} delegating parse behavior to a
 * {@link com.bigcloud.djomo.Resolver} registered for the modeled interface or
 * abstract type.
 */
public class ResolverModel<T> extends BaseModel<T> {
	private final Resolver<T> resolver;
	private final ModelContext context;
	private final Type[] typeArgs;
	private final Model visitModel;

	public ResolverModel(Type type, ModelContext context, Resolver<T> resolver) {
		super(type, context);
		if (!this.type.isInterface() && !Modifier.isAbstract(this.type.getModifiers())) {
			throw new IllegalArgumentException(
					"Resolvers may only be used with interfaces or abstract classes; for other classes like "
							+ this.type.getTypeName() + " use a ParserFilter");
		}
		if(type instanceof ParameterizedType) {
			typeArgs =  ((ParameterizedType) type).getActualTypeArguments();
		}
		else {
			typeArgs = null;
		}
		this.context = context;
		this.resolver = resolver.clone();
		this.resolver.init(context, typeArgs);
		if(this.resolver instanceof Resolver.Substitute sub) {
			this.visitModel = sub.getSubstitute();
		}
		else {
			this.visitModel = models.anyModel;
		}
	}

	@Override
	public T convert(Object o) {
		return resolver.resolve(new InstanceParser(context.models(), o));
	}

	@Override
	public T parse(Parser parser) {
		return resolver.resolve(parser);
	}

	@Override
	public void visit(T obj, Visitor visitor) {
		visitModel.visit(obj, visitor);
	}

	public Resolver<T> getResolver() {
		return resolver;
	}

}
