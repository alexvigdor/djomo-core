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
package com.bigcloud.djomo.test;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.Models;
import com.bigcloud.djomo.Resolver;
import com.bigcloud.djomo.StaticType;
import com.bigcloud.djomo.annotation.Parse;
import com.bigcloud.djomo.annotation.Visit;
import com.bigcloud.djomo.api.Filters;
import com.bigcloud.djomo.api.ListModel;
import com.bigcloud.djomo.api.Model;
import com.bigcloud.djomo.api.ObjectModel;
import com.bigcloud.djomo.api.ParserFilter;
import com.bigcloud.djomo.api.ParserFilterFactory;
import com.bigcloud.djomo.api.TemporalType;
import com.bigcloud.djomo.api.Visitor;
import com.bigcloud.djomo.api.VisitorFilter;
import com.bigcloud.djomo.api.parsers.TemporalParser;
import com.bigcloud.djomo.api.parsers.UuidParser;
import com.bigcloud.djomo.api.visitors.ListVisitor;
import com.bigcloud.djomo.api.visitors.ObjectVisitor;
import com.bigcloud.djomo.api.visitors.TemporalVisitor;
import com.bigcloud.djomo.api.visitors.UuidVisitor;
import com.bigcloud.djomo.base.BaseParserFilter;
import com.bigcloud.djomo.error.AnnotationException;
import com.bigcloud.djomo.filter.FilterField;
import com.bigcloud.djomo.filter.FilterListModel;
import com.bigcloud.djomo.filter.FilterFieldObjectModel;
import com.bigcloud.djomo.filter.parsers.ExcludeParser;
import com.bigcloud.djomo.filter.parsers.FieldParser;
import com.bigcloud.djomo.filter.parsers.IncludeParser;
import com.bigcloud.djomo.filter.parsers.MultiFilterParser;
import com.bigcloud.djomo.filter.parsers.OmitNullFieldParser;
import com.bigcloud.djomo.filter.parsers.RenameParser;
import com.bigcloud.djomo.filter.visitors.ExcludeVisitor;
import com.bigcloud.djomo.filter.visitors.FieldVisitor;
import com.bigcloud.djomo.filter.visitors.IncludeVisitor;
import com.bigcloud.djomo.filter.visitors.MultiFilterVisitor;
import com.bigcloud.djomo.filter.visitors.OmitNullFieldVisitor;
import com.bigcloud.djomo.filter.visitors.PathVisitor;
import com.bigcloud.djomo.filter.visitors.RenameVisitor;

import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import lombok.Value;

public class FilterTest {
	Json json = new Json();
	
	List regularList;
	List circularList;
	Map regularObject;
	Map circularObject;
	
	@BeforeClass
	public void setup() {
		regularList = new ArrayList<>();
		circularList = new ArrayList<>();
		regularList.add("a");
		circularList.add("a");
		circularList.add(circularList);
		regularObject = new HashMap<>();
		circularObject = new HashMap<>();
		Map indirectObject = new HashMap();
		indirectObject.put("c", "d");
		regularObject.put("a", "b");
		regularObject.put("e", indirectObject);
		Map indirectCircularObject = new HashMap();
		indirectCircularObject.put("c", "d");
		indirectCircularObject.put("f", circularObject);
		circularObject.put("a", "b");
		circularObject.put("e", indirectCircularObject);
	}

	public interface Named{
		String name();
	}
	public record Gadget(String name, Gear gear, Gauge gauge) implements Named {}

	public record Gear(String name, Double value, Double radius) implements Named {}

	public record Gauge(String name, Double value, Double max) implements Named {}

	@Visit(value = IncludeVisitor.class, type = Gauge.class, arg = { "name", "value" })
	@Visit(value = ExcludeVisitor.class, type = Gear.class, arg = "value")
	@Visit(value = RenameVisitor.class, type=Named.class, arg = { "name", "n" }, path = { "$.gauge", "$.gauge..*", "$.gear", "$.gear..*" })
	@Visit(OmitNullFieldVisitor.class)
	@Parse(value = RenameParser.class, type=Named.class, arg = { "n", "name" }, path = { "$.gauge.*", "$.gear.*" })
	@Parse(value = ExcludeParser.class, type = Gauge.class, arg = "value")
	public class GadgetFilters {}

	@Test
	public void testAnnotations() throws IOException {
		Json json = Json.builder().scan(GadgetFilters.class).build();
		Gadget gadget = new Gadget("gizmo", new Gear("spur", 13.7, 8.0), new Gauge("pressure", 15.0, 20.0));
		String str = json.toString(gadget);
		Assert.assertEquals(str,
				"{\"gauge\":{\"n\":\"pressure\",\"value\":15.0},\"gear\":{\"n\":\"spur\",\"radius\":8.0},\"name\":\"gizmo\"}");
		Gadget roundTrip = json.fromString(str, Gadget.class);
		Assert.assertEquals(json.toString(roundTrip),
				"{\"gauge\":{\"n\":\"pressure\"},\"gear\":{\"n\":\"spur\",\"radius\":8.0},\"name\":\"gizmo\"}");
	}
	@Test
	public void testConstructorMatching() {
		Json json = new Json();
		ParserFilterFactory[] filters = json.getAnnotationProcessor().parserFilters(CustomFilter.class);
		Assert.assertEquals(filters.length, 1);
		Assert.assertEquals(filters[0].getClass(), CustomFilter.class);
		CustomFilter cf = (CustomFilter) filters[0];
		Assert.assertEquals(cf.clazz, Date.class);
		Assert.assertEquals(cf.models, json.models());
		Assert.assertEquals(cf.method, "method");
		Assert.assertEquals(cf.arg[0],  "arg1");
	}

	@Parse(value = CustomFilter.class, type = Date.class, arg = { "method", "arg1" })
	public static class CustomFilter extends BaseParserFilter {
		Class clazz;
		Models models;
		String method;
		String[] arg;

		public CustomFilter(Model model, Class clazz) {
			// bogus constructor to test matching
			this.clazz = clazz;
		}

		public CustomFilter(Class clazz, Model model) {
			// bogus constructor to test matching
			this.clazz = clazz;
		}

		public CustomFilter(Class clazz, Models models, String method, String arg, String excess) {
			// bogus constructor to test matching
			this.clazz = clazz;
		}
		public CustomFilter(Class clazz, Models models, String method, String... arg) {
			this.clazz = clazz;
			this.models = models;
			this.method = method;
			this.arg = arg;
		}
	}

	@Test
	public void testMultiVisitor() {
		Json json = Json.builder().scan(IncludeAndRenameVisitor.class).build();
		Thing in = new Thing("foo", "bar");
		String str = json.toString(in);
		Assert.assertEquals(str, "{\"n\":\"OOF\"}");
	}

	@Visit(IncludeAndRenameVisitor.class)
	public static class IncludeAndRenameVisitor extends MultiFilterVisitor {
		public IncludeAndRenameVisitor(Models models) throws IllegalAccessException {
			super(new IncludeVisitor<>(Thing.class, "name"),
					new FieldVisitor<>(Thing.class, "name", Filters.visitString((s,v)->v.visitString(new StringBuilder(s).reverse().toString().toUpperCase()))),
					new RenameVisitor(Thing.class, "name", "n"));
		}
	}

	@Test
	public void testMultiParser() throws IOException {
		Json json = Json.builder().scan(IncludeAndRenameParser.class).build();
		String data = "{\"n\":\"OOF\",\"type\":\"bar\"}";
		Thing parsed = json.fromString(data, Thing.class);
		Assert.assertEquals(parsed, new Thing("foo", null));
	}

	@Parse(IncludeAndRenameParser.class)
	public static class IncludeAndRenameParser extends MultiFilterParser {
		public IncludeAndRenameParser(Models models) throws IllegalAccessException {
			super(
					new RenameParser(Thing.class, "n", "name"),
					new FieldParser<>(Thing.class, "name", Filters.parseString(
							parser -> new StringBuilder(parser.parseString()).reverse().toString().toLowerCase())),
					new IncludeParser<>(Thing.class, "name"));
		}
	}

	public static record Thing(String name, String type) {}

	@Test
	public void testInjection() throws IOException {
		Dao<Thing> dao = new Dao<Thing>();
		Things things = new Things();
		UUIDs uuids = new UUIDs();
		uuids.main  = UUID.randomUUID();
		things.main = new Thing("Main thing", "main");
		dao.put(uuids.main, things.main);
		for (int i = 0; i < 5; i++) {
			UUID id = UUID.randomUUID();
			Thing thing = new Thing("Thing " + i, "thing");
			dao.put(id, thing);
			uuids.data.add(id);
			things.data.add(thing);
		}
		Json json = Json.builder().inject(dao)
				.scan(DaoListLoader.class, DaoFieldLoader.class)
				.build();
		String str = json.toString(uuids);
		Things rt = json.fromString(str, Things.class);
		Assert.assertEquals(rt, things);
	}
	
	@EqualsAndHashCode
	@ToString
	public static class UUIDs {
		public UUID main;
		public List<UUID> data = new ArrayList<>();
	}
	@EqualsAndHashCode
	@ToString
	public static class Things {
		public Thing main;
		public List<Thing> data = new ArrayList<>();
	}

	@Test(expectedExceptions = AnnotationException.class)
	public void testMissingVisitorInjection() throws IOException {
		json.builder().scan(DaoListLoader.class).build();
	}

	@Visit(DaoListLoader.class)
	public static class DaoListLoader implements ListVisitor {
		final Dao dao;
		final Model<UUID> uuidModel;
		final ListModel listLoader;

		public DaoListLoader(Dao dao, Models models) {
			this.dao = dao;
			this.uuidModel = models.get(UUID.class);
			listLoader = new FilterListModel(models.listModel) {
				@Override
				public void visitItems(Object t, Visitor visitor) {
					listModel.stream(t).map(u -> dao.get((UUID)u)).forEach( i -> {
						if(i!=null) {
							visitor.visitListItem();
							visitor.visit(i);
						}
					});
				}
			};
		}

		@Override
		public void visitList(Object list, ListModel model, Visitor visitor) {
			if(model.itemModel() == uuidModel) {
				model = listLoader;
			}
			visitor.visitList(list, model);
		}

	}
	@Visit(value=DaoFieldLoader.class,type = UUIDs.class)
	public static class DaoFieldLoader implements ObjectVisitor {
		final Dao dao;
		final ObjectModel filterModel;
		
		public DaoFieldLoader(Dao dao, ObjectModel<UUIDs> model,  Models models) {
			this.dao = dao;
			Model<UUID> uuidModel = models.get(UUID.class);
			filterModel = new FilterFieldObjectModel<>(model, model.fields().stream()
					.map(field -> {
					if(field.model() == uuidModel) {
						return new FilterField(field) {
							
							@Override
							public void visit(Object source, Visitor visitor) {
								visitor.visitObjectField(field.key());
								visitor.visit(dao.get((UUID) field.get(source)));
							}
							
						};
					}
					return field;
				})
			);
			
		}
		

		@Override
		public void visitObject(Object object, ObjectModel model, Visitor visitor) {
			if(object instanceof UUIDs) {
				model = filterModel;
			}
			visitor.visitObject(object, model);
		}
		
	}
	

	public static class Dao<T> {
		private ConcurrentHashMap<UUID, T> data = new ConcurrentHashMap<>();

		public T get(UUID id) {
			return data.get(id);
		}

		public void put(UUID id, T obj) {
			data.put(id, obj);
		}
	}

	@Test(expectedExceptions = AnnotationException.class)
	public void testMissingParserInjection() throws IOException {
		json.builder().scan(TroubleMaker.class).build();
	}

	@Parse(TroubleMaker.class)
	public static class TroubleMaker extends BaseParserFilter {
		public TroubleMaker(String name) {

		}

		public TroubleMaker(Dao dao, String name) {

		}
	}
	
	public static class GuidDao {
		Map<UUID, GuidDoc> items = new ConcurrentHashMap<>();

		public GuidDoc getData(UUID id) {
			return items.get(id);
		}

		public void setData(UUID id, GuidDoc data) {
			items.put(id, data);
		}
	}

	@Value
	@Builder
	public static class GuidDoc {
		String title;
		UUID parent;
		List<UUID> children;
	}

	public static class GuidExpander implements UuidVisitor {
		final GuidDao dao;

		public GuidExpander(GuidDao dao) {
			this.dao = dao;
		}

		@Override
		public void visitUUID(UUID uuid, Visitor visitor) {
			visitor.visit(dao.getData(uuid));
		}

	}

	@Test
	public void expandGuid() {
		GuidDao dao = new GuidDao();
		UUID docId = UUID.randomUUID();
		UUID parentId = UUID.randomUUID();
		List<UUID> children = Stream.generate(UUID::randomUUID).limit(5).toList();
		dao.setData(parentId, GuidDoc.builder().title("Parent").children(List.of(docId)).build());
		for (int i = 1; i <= children.size(); i++) {
			dao.setData(children.get(i - 1), GuidDoc.builder().title("Child " + i).parent(docId).build());
		}
		GuidDoc doc = GuidDoc.builder().title("Document").parent(parentId).children(children).build();
		dao.setData(docId, doc);
		Json json = Json.builder().visit(
				PathVisitor.builder()
						.filter("$..*", new GuidExpander(dao))
						.filter("$..*", new OmitNullFieldVisitor())
						.filter("$..parent", new ExcludeVisitor(GuidDoc.class, "children"))
						.filter("$..children[*]", new ExcludeVisitor(GuidDoc.class, "parent"))
						.build())
				.build();
		String str = json.toString(doc);
		Assert.assertEquals(str, "{\"children\":[{\"title\":\"Child 1\"},{\"title\":\"Child 2\"},{\"title\":\"Child 3\"},{\"title\":\"Child 4\"},{\"title\":\"Child 5\"}],\"parent\":{\"title\":\"Parent\"},\"title\":\"Document\"}");
	}

	@Value
	@Builder
	public static class LanesDoc {
		UUID id;
		Instant when;
	}

	@Value
	@Builder
	public static class MixedTemporalDoc {
		Instant when;
		LocalDate day;
	}

	static byte[] uuidBytes(UUID uuid) {
		return java.nio.ByteBuffer.allocate(16)
				.putLong(uuid.getMostSignificantBits())
				.putLong(uuid.getLeastSignificantBits())
				.array();
	}

	/**
	 * Named implementation of a typed temporal filter; its concrete type
	 * parameter (Instant) is resolvable via ConcreteType, so the untyped
	 * newVisitorFilter() factory produces a filter bounded to Instant.
	 */
	static class TruncatingInstantVisitor implements TemporalVisitor<Instant> {
		final List<Instant> seen;

		TruncatingInstantVisitor(List<Instant> seen) {
			this.seen = seen;
		}

		@Override
		public void visitTemporal(Instant time, Visitor visitor) {
			seen.add(time);
			visitor.visitTemporal(time.truncatedTo(ChronoUnit.SECONDS));
		}
	}

	@Test
	public void testDedicatedLanes() throws IOException {
		// UUID and temporal values flow through dedicated visitor and parser
		// lanes rather than the model-based hooks; the dedicated filter
		// interfaces intercept them without matching on model type or path
		UUID id = UUID.randomUUID();
		Instant when = Instant.parse("2024-05-31T12:34:56.789Z");
		LanesDoc doc = LanesDoc.builder().id(id).when(when).build();
		List<UUID> seenUuids = new ArrayList<>();
		List<Instant> seenTimes = new ArrayList<>();
		UuidVisitor uuidVisitor = (value, visitor) -> {
			seenUuids.add(value);
			visitor.visitUUID(value);
		};
		TemporalVisitor<Instant> temporalVisitor = (value, visitor) -> {
			seenTimes.add(value);
			visitor.visitTemporal(value);
		};
		String expected = json.toString(doc);
		String str = json.toString(doc, uuidVisitor, temporalVisitor);
		Assert.assertEquals(seenUuids, List.of(id));
		Assert.assertEquals(seenTimes, List.of(when));
		Assert.assertEquals(str, expected);
		// the parser lanes are intercepted the same way; the filter parses
		// each value once and returns it, consuming the stream position
		List<UUID> seenParseUuids = new ArrayList<>();
		List<Instant> seenParseTimes = new ArrayList<>();
		UuidParser uuidParser = parser -> {
			UUID value = parser.parseUUID();
			seenParseUuids.add(value);
			return value;
		};
		TemporalParser<Instant> temporalParser = (type, parser) -> {
			Instant value = parser.parseTemporal(type);
			seenParseTimes.add(value);
			return value;
		};
		LanesDoc roundTrip = json.fromString(str, LanesDoc.class, uuidParser, temporalParser);
		Assert.assertEquals(seenParseUuids, List.of(id));
		Assert.assertEquals(seenParseTimes, List.of(when));
		Assert.assertEquals(roundTrip, doc);
	}

	@Test
	public void testTypedTemporalVisitorFilter() throws IOException {
		Instant when = Instant.parse("2024-05-31T12:34:56.789Z");
		LocalDate day = LocalDate.of(2024, 5, 31);
		MixedTemporalDoc doc = MixedTemporalDoc.builder().when(when).day(day).build();
		// a named implementation of TemporalVisitor<Instant> resolves its type
		// parameter, so the filter is bounded to Instant: it intercepts and
		// rewrites Instant values, while other temporal types pass through
		// untouched
		List<Instant> seen = new ArrayList<>();
		String str = json.toString(doc, new TruncatingInstantVisitor(seen));
		Assert.assertEquals(seen, List.of(when));
		MixedTemporalDoc roundTrip = json.fromString(str, MixedTemporalDoc.class);
		Assert.assertEquals(roundTrip, MixedTemporalDoc.builder()
				.when(when.truncatedTo(ChronoUnit.SECONDS))
				.day(day)
				.build());
	}

	@Test
	public void testTypedTemporalParserFilter() throws IOException {
		Instant when = Instant.parse("2024-05-31T12:34:56.789Z");
		LocalDate day = LocalDate.of(2024, 5, 31);
		MixedTemporalDoc doc = MixedTemporalDoc.builder().when(when).day(day).build();
		String str = json.toString(doc);
		// a filter bounded via newParserFilter(Class) intercepts only Instant
		// values, rewriting them while the LocalDate passes through
		List<Instant> seen = new ArrayList<>();
		TemporalParser<Instant> temporalParser = (type, parser) -> {
			Assert.assertEquals(type, TemporalType.INSTANT);
			Instant value = parser.parseTemporal(type);
			seen.add(value);
			return value.truncatedTo(ChronoUnit.SECONDS);
		};
		ParserFilterFactory bounded = () -> temporalParser.newParserFilter(Instant.class);
		MixedTemporalDoc roundTrip = json.fromString(str, MixedTemporalDoc.class, bounded);
		Assert.assertEquals(seen, List.of(when));
		Assert.assertEquals(roundTrip, MixedTemporalDoc.builder()
				.when(when.truncatedTo(ChronoUnit.SECONDS))
				.day(day)
				.build());
	}

	@Test
	public void testUntypedTemporalFilterCoversAllTemporalTypes() throws IOException {
		Instant when = Instant.parse("2024-05-31T12:34:56.789Z");
		LocalDate day = LocalDate.of(2024, 5, 31);
		MixedTemporalDoc doc = MixedTemporalDoc.builder().when(when).day(day).build();
		// a lambda assigned to a typed TemporalVisitor variable is still an
		// untyped filter at runtime: it intercepts every temporal value in the
		// stream, whatever its concrete type
		List<TemporalAccessor> seen = new ArrayList<>();
		TemporalVisitor<TemporalAccessor> temporalVisitor = (value, visitor) -> {
			seen.add(value);
			visitor.visitTemporal(value);
		};
		String str = json.toString(doc, temporalVisitor);
		Assert.assertEquals(seen.size(), 2);
		Assert.assertTrue(seen.contains(when));
		Assert.assertTrue(seen.contains(day));
		MixedTemporalDoc roundTrip = json.fromString(str, MixedTemporalDoc.class);
		Assert.assertEquals(roundTrip, doc);
	}

	@Test
	public void testBoundedTemporalFiltersViaFiltersHelper() throws IOException {
		Instant when = Instant.parse("2024-05-31T12:34:56.789Z");
		LocalDate day = LocalDate.of(2024, 5, 31);
		MixedTemporalDoc doc = MixedTemporalDoc.builder().when(when).day(day).build();
		// the Filters helper methods bounded by concrete type produce filters
		// that intercept only Instant values, on both the visitor and parser
		// lanes
		List<Instant> seen = new ArrayList<>();
		TemporalVisitor<Instant> temporalVisitor = (value, visitor) -> {
			seen.add(value);
			visitor.visitTemporal(value.truncatedTo(ChronoUnit.SECONDS));
		};
		VisitorFilter visitorFilter = Filters.visitTemporal(Instant.class, temporalVisitor);
		String str = json.toString(doc, visitorFilter);
		Assert.assertEquals(seen, List.of(when));
		List<Instant> seenParse = new ArrayList<>();
		TemporalParser<Instant> temporalParser = (type, parser) -> {
			Assert.assertEquals(type, TemporalType.INSTANT);
			Instant value = parser.parseTemporal(type);
			seenParse.add(value);
			return value.truncatedTo(ChronoUnit.SECONDS);
		};
		ParserFilter parserFilter = Filters.parseTemporal(Instant.class, temporalParser);
		MixedTemporalDoc roundTrip = json.fromString(str, MixedTemporalDoc.class, parserFilter);
		// the visitor filter already truncated the serialized value, so the
		// parse filter sees the truncated instant
		Assert.assertEquals(seenParse, List.of(when.truncatedTo(ChronoUnit.SECONDS)));
		Assert.assertEquals(roundTrip, MixedTemporalDoc.builder()
				.when(when.truncatedTo(ChronoUnit.SECONDS))
				.day(day)
				.build());
	}

	@Test
	public void testUntypedTemporalFiltersViaFiltersHelper() throws IOException {
		Instant when = Instant.parse("2024-05-31T12:34:56.789Z");
		LocalDate day = LocalDate.of(2024, 5, 31);
		MixedTemporalDoc doc = MixedTemporalDoc.builder().when(when).day(day).build();
		// the untyped Filters helper methods apply the filter to every temporal
		// value in the stream, whatever its concrete type
		List<TemporalAccessor> seen = new ArrayList<>();
		TemporalVisitor<TemporalAccessor> temporalVisitor = (value, visitor) -> {
			seen.add(value);
			visitor.visitTemporal(value);
		};
		VisitorFilter visitorFilter = Filters.visitTemporal(temporalVisitor);
		String str = json.toString(doc, visitorFilter);
		Assert.assertEquals(seen.size(), 2);
		Assert.assertTrue(seen.contains(when));
		Assert.assertTrue(seen.contains(day));
		List<TemporalAccessor> seenParse = new ArrayList<>();
		TemporalParser<TemporalAccessor> temporalParser = (type, parser) -> {
			TemporalAccessor value = parser.parseTemporal(type);
			seenParse.add(value);
			return value;
		};
		ParserFilter parserFilter = Filters.parseTemporal(temporalParser);
		MixedTemporalDoc roundTrip = json.fromString(str, MixedTemporalDoc.class, parserFilter);
		Assert.assertEquals(seenParse.size(), 2);
		Assert.assertTrue(seenParse.contains(when));
		Assert.assertTrue(seenParse.contains(day));
		Assert.assertEquals(roundTrip, doc);
	}

	@Test
	public void testUuidFiltersViaFiltersHelper() throws IOException {
		UUID id = UUID.randomUUID();
		Instant when = Instant.parse("2024-05-31T12:34:56.789Z");
		LanesDoc doc = LanesDoc.builder().id(id).when(when).build();
		// the Filters helper methods produce UUID-lane filters that intercept
		// only UUID values, leaving temporal values to flow through
		List<UUID> seen = new ArrayList<>();
		UuidVisitor uuidVisitor = (value, visitor) -> {
			seen.add(value);
			visitor.visitUUID(value);
		};
		VisitorFilter visitorFilter = Filters.visitUUID(uuidVisitor);
		String str = json.toString(doc, visitorFilter);
		Assert.assertEquals(seen, List.of(id));
		List<UUID> seenParse = new ArrayList<>();
		UuidParser uuidParser = parser -> {
			UUID value = parser.parseUUID();
			seenParse.add(value);
			return value;
		};
		ParserFilter parserFilter = Filters.parseUUID(uuidParser);
		LanesDoc roundTrip = json.fromString(str, LanesDoc.class, parserFilter);
		Assert.assertEquals(seenParse, List.of(id));
		Assert.assertEquals(roundTrip, doc);
	}

	@Test
	public void testUuidVisitorRewriteViaFiltersHelper() throws IOException {
		UUID id = UUID.randomUUID();
		LanesDoc doc = LanesDoc.builder().id(id).when(Instant.parse("2024-05-31T12:34:56.789Z")).build();
		// a filter produced by Filters.visitUUID can rewrite the value on the
		// way out: the UUID is replaced by a deterministic name-based UUID
		List<UUID> seen = new ArrayList<>();
		UuidVisitor uuidVisitor = (value, visitor) -> {
			seen.add(value);
			visitor.visitUUID(UUID.nameUUIDFromBytes(uuidBytes(id)));
		};
		String str = json.toString(doc, Filters.visitUUID(uuidVisitor));
		Assert.assertEquals(seen, List.of(id));
		LanesDoc roundTrip = json.fromString(str, LanesDoc.class);
		Assert.assertEquals(roundTrip.getId(), UUID.nameUUIDFromBytes(uuidBytes(id)));
		Assert.assertNotEquals(roundTrip.getId(), id);
	}

	@Test
	public void testConcurrentMapProtection() throws IOException {
		Json json = Json.builder().models(
				Models.builder()
						.resolver(new Resolver.Substitute<>(Map.class, ConcurrentHashMap.class))
						.build())
				.parse(new OmitNullFieldParser())
				.build();
		Map map = json.fromString("{\"a\":null,\"b\":1}", Map.class);
		Assert.assertTrue(map instanceof ConcurrentHashMap);
		Assert.assertEquals(json.toString(map), "{\"b\":1}");
	}

	@Visit(OmitNullFieldVisitor.class)
	@Parse(OmitNullFieldParser.class)
	public static class UnTypedOmitNullConfiguration {}

	@Visit(value = OmitNullFieldVisitor.class, type = GuidDoc.class)
	@Parse(value = OmitNullFieldParser.class, type = GuidDoc.class)
	public static class TypedOmitNullConfiguration {}

	@Test
	public void testUntypedOmitNull() throws IOException {
		Json json = Json.builder().scan(UnTypedOmitNullConfiguration.class).build();
		GuidDoc doc = GuidDoc.builder().title("Test").parent(null).children(null).build();
		Map map = new LinkedHashMap();
		map.put("doc", doc);
		map.put("opt", null);
		String str = json.toString(map);
		Assert.assertEquals(str, "{\"doc\":{\"title\":\"Test\"}}");
		var rmap = json.fromString("{\"doc\":{\"title\":\"Test\"},\"opt\":null}",
				new StaticType<Map<String, GuidDoc>>() {});
		Assert.assertEquals(rmap.get("doc"), doc);
		Assert.assertFalse(rmap.containsKey("opt"));
	}

	@Test
	public void testTypedOmitNull() throws IOException {
		Json json = Json.builder().scan(TypedOmitNullConfiguration.class).build();
		GuidDoc doc = GuidDoc.builder().title("Test").parent(null).children(null).build();
		Map map = new LinkedHashMap();
		map.put("doc", doc);
		map.put("opt", null);
		String str = json.toString(map);
		Assert.assertEquals(str, "{\"doc\":{\"title\":\"Test\"},\"opt\":null}");
		var rmap = json.fromString("{\"doc\":{\"title\":\"Test\"},\"opt\":null}",
				new StaticType<Map<String, GuidDoc>>() {});
		Assert.assertEquals(rmap.get("doc"), doc);
		Assert.assertTrue(rmap.containsKey("opt"));
	}

}
