# djomo :: dynamic json models for Java and JAX-RS

a small, fast and extensible java library for reading and writing JSON and performing data transformations

## What is djomo?

djomo is a JSON processing library for Java designed according to the Open/Closed principle, to allow the composition of arbitrary parser and serializer features on top of a fast, lean core. 

A pair of interfaces (`Parser`, `Visitor`) represent all the operations involved in parsing and serializing objects, and corresponding filter interfaces (`ParserFilter`, `VisitorFilter`) allow you to implement filters that can intercept each step of parsing or serializing. A `Filters` helper interface makes it easy to create specialized filters using functional interfaces like `IntVisitor` and `IntParser`. A matching pair of annotations (`@Parse`, `@Visit`) allow declarative use of any filter with dependency injection and filter scoping based on path and type.

Another set of interfaces represent data Models (which might be `ListModel`, `ObjectModel`), and users can apply custom Models for unique data types by developing a `ModelFactory` plugin, or by writing a filter that injects a custom Model into the Parser or Visitor.

Provided filter implementations include limiting the set of fields visited for an object, renaming object fields, excluding null values, limiting nesting depth, limiting collection sizes, reducing objects to lists of field values, and applying path-based filters to specific locations in a model.  Additional base classes make it simple to write filters to transform one data type to another, to inject computed field values, or to transform a specific field of an object. Filters are applied in a feed-forward and just-in-time fashion, avoiding extra data copies, mutations or the overhead of processing and holding a complete transformed data model in memory.

Out of the box, djomo provides Models for many common Java types, including Strings and primitives, arrays, collections (lists and maps), beans, records, builders, java.time objects, Enums and EnumMaps, UUIDs, URIs and URLs, along with more complex types such as java.util.concurrent.atomic.*, Future, Stream, Supplier, and Optional. 

### djomo starter

The two core classes you will use are `com.bigcloud.djomo.Models` and `com.bigcloud.djomo.Json`. 

`Models` is a heavyweight and preferably long-lived object that acts as a pull-through cache for Model implementations. `Models` can be built with custom `ModelFactory` implementations that lazy-load models on demand, and `Resolver` implementations to pick a concrete type when parsing to an abstract model or interface. 

`Json` is a lighter class that provides convenient methods for parsing and serializing, but it must construct a Models instance internally if you don't pass one in.  

Here's a quick look at basic parsing and serializing using the `read`, `write`, `fromString` and `toString` methods of Json.  Read and write are overloaded to accept either binary streams of UTF-8 encoded text or character readers/writers.  All these methods also accept filters as varargs at the end of the method call, that will be invoked during that operation; filters are covered in more depth below.

```
import com.bigcloud.djomo.Json;

Json json = new Json();
List<Integer> data = List.of(1, 2, 3);
ByteArrayOutputStream binOut = new ByteArrayOutputStream();
json.write(data, binOut);
Object roundTrip = json.read(binOut.toByteArray());
assertEquals(roundTrip, data);
roundTrip = json.read(new ByteArrayInputStream(binOut.toByteArray()));
assertEquals(roundTrip, data);

CharArrayWriter charOut = new CharArrayWriter();
json.write(data, charOut);
roundTrip = json.read(new StringReader(charOut.toString()));
assertEquals(roundTrip, data);
roundTrip = json.fromString(charOut.toString());
assertEquals(json.toString(data), charOut.toString());
```

Now let's serialize and parse regular collections; while in this example `Map.of(...)` does not produce an ordered map, `Json.fromString(...)` does by default return a LinkedHashMap that maintains the field order of the source json.

```
Json json = new Json();
Map data = Map.of("name", "John Doe", "age", 42, "aliases", List.of("Johnny", "Jawn"));
String str = json.toString(data);
Object round = json.fromString(str);
assertEquals(round, data);
```

Visiting models during serialization always relies on the actual type of the objects encountered when walking the model; during parsing the target model must be passed in to get anything other than LinkedHashMaps, Lists, Strings and primitives back.  The target model can be specified as a class:

```
public class MyBean{
	public String name;
	public int age;
	public List<String> aliases;
}

Json json = new Json();
String str = "{\"age\":42,\"aliases\":[\"Johnny\",\"Jawn\"],\"name\":\"John Doe\"}";
MyBean mb = json.fromString(str, MyBean.class);
String round = json.toString(mb);
assertEquals(round, str);
```

You can also specify the target model using generic collection definitions using the `StaticType` abstract class.  In this example, we would normally get a List of Integers parsing this json, but using StaticType we declare we want Doubles instead.

```
import com.bigcloud.djomo.StaticType;

Json json = new Json();
String str = "[1,2,3,4]";
List<Double> data = json.fromString(str, new StaticType<List<Double>>() {});
assertEquals(data.get(0).getClass(), Double.class);
```

While that approach is clean and compiler friendly when you know the concrete target type when you're writing the code, there may be times you want to be more flexible.  In this case we can use the ModelType helper

```
import com.bigcloud.djomo.ModelType;

Json json = new Json();
String str = "[1,2,3,4]";
Object data = json.fromString(str, ModelType.of(List.class, Double.class));
String round = json.toString(data);
assertEquals(round, "[1.0,2.0,3.0,4.0]");
```

You can also parse into an existing object to perform a merge of the models.  This can be used to support partial updates with list merging.  Using the MyBean class above:

```
Json json = new Json();
String str1 = "{\"name\":\"First\",\"age\":1,\"aliases\":[\"uno\"]}";
String str2 = "{\"name\":\"Second\",\"aliases\":[\"dos\"]}";
MyBean mb = json.fromString(str1, MyBean.class);
mb = json.fromString(str2, mb);
assertEquals(json.toString(mb), "{\"age\":1,\"aliases\":[\"uno\",\"dos\"],\"name\":\"Second\"}");
```

#### Resolver: Parsing to interfaces and abstract classes

If you need to perform polymorphic deserialization, for example due to an interface in the model for which an implementation must be chosen, you can use a Resolver to implement the custom logic.  In the simplest case, you might just need to substitute a concrete implementation of the interface.  We can create a subclass of Resolver.Substitute with concrete types and add it the Models at build time.

```
import com.bigcloud.djomo.Models;
import com.bigcloud.djomo.Resolver;

public interface Person {
	String getName();
	List<Person> getFriends();
}

@Value
@Builder
public class PersonImpl implements Person {
	String name;
	List<Person> friends;
}

public class PersonResolver extends Resolver.Substitute<Person, PersonImpl> {
}

Models models = Models.builder().resolver(new PersonResolver()).build();
Json json = new Json(models);
String str = "{\"name\":\"Jim\",\"friends\":[{\"name\":\"John\"}]}";
Person person = json.fromString(str, Person.class);
assertEquals(person.getFriends().get(0).getName(), "John");
```
 
It is also possible to permanently attach a Resolver to a class or interface under your control using the @Resolve annotation, in which case you do not need to explicitly configure the resolver as above.

```
@Resolve(PersonResolver.class)
public interface Person {
	String getName();
	List<Person> getFriends();
}
Json json = new Json();
String str = "{\"name\":\"Jim\",\"friends\":[{\"name\":\"John\"}]}";
Person person = json.fromString(str, Person.class);
assertEquals(person.getFriends().get(0).getName(), "John");
```

In other cases you might need to parse and analyze a JSON structure to determine the right implementation to choose.  In this example we have a Resolver that first parses the JSON to a Map, and uses the value of a field to decide which implementation to choose.  It then converts the parsed Map into the selected model.

```
public interface CarPart {
	String getType();
}

public class Wheel implements CarPart {
	@Override
	public String getType() {
		return "wheel";
	}
}

public class Windshield implements CarPart {
	@Override
	public String getType() {
		return "windshield";
	}
}

public static class CarPartResolver extends Resolver<CarPart> {
	Model<Map> mapModel;
	Model<Wheel> wheelModel;
	Model<Windshield> windshieldModel;

	@Override
	public void init(ModelContext models, Type[] args) {
		mapModel = models.get(Map.class);
		wheelModel = models.get(Wheel.class);
		windshieldModel = models.get(Windshield.class);
	}

	@Override
	public CarPart resolve(Parser parser) {
		var data = mapModel.parse(parser);
		String type = String.valueOf(data.get("type"));
		Model<? extends CarPart> model = switch (type) {
			case "wheel" -> wheelModel;
			case "windshield" -> windshieldModel;
			default -> throw new IllegalArgumentException("Unknown part " + type);
		};
		return model.convert(data);
	}
}

Json json = new Json(Models.builder().resolver(new CarPartResolver()).build());
String str = "[{\"type\":\"wheel\"},{\"type\":\"windshield\"}]";
List<CarPart> parts = json.fromString(str, new StaticType<List<CarPart>>() {});
assertEquals(parts.get(0).getClass(), Wheel.class);
assertEquals(parts.get(1).getClass(), Windshield.class);
```

#### Models: customizing how objects are represented in JSON

There are two approaches to customizing JSON representations of objects in Djomo; in this section we will look at implementing the Model interface, which defines the default parsing and visiting rules for a type in a Json instance. 
Default models are provided for many core java objects, as well as objects following standard JavaBean or static Builder syntax.  You can load custom models using the ModelFactory interface; custom models will apply to all instances of
that object type in a full object graph during parsing or visiting.  It is also possible to apply custom models conditionally, for example only at certain JSON paths or in certain object fields, using Filters, which are covered in the next section; filters intercept the call stack so can perform dynamic manipulations of the json representation, but have a bit of additional processing overhead compared to using custom Models that are registered globally.  

Here's a simple model we will also look at later with filters:

```
@Value
@Builder
public static class Contact {
	String firstName;
	String lastName;
}
```

The default model in Djomo will generate JSON for this in an object format:

```
{"firstName":"John","lastName":"Von Doe"}
```

But let's say we want a more compact single-string representation; we can implement a custom model to perform the transformation.

```
class ContactModel extends BaseModel<Contact> {

	public ContactModel(Type type, ModelContext context) {
		super(type, context);
	}

	@Override
	public Contact parse(Parser parser) {
		String fullName = parser.parseString().toString();
		String[] nameParts = fullName.split("\\s+", 2);
		Contact.ContactBuilder builder = Contact.builder();
		builder.firstName(nameParts[0]);
		if (nameParts.length > 1) {
			builder.lastName(nameParts[1]);
		}
		return builder.build();
	}

	@Override
	public void visit(Contact contact, Visitor visitor) {
		String fullName = contact.getFirstName();
		if (contact.getLastName() != null) {
			fullName = fullName + " " + contact.getLastName();
		}
		visitor.visitString(fullName);
	}
	
};
```

We can register this model and see it in effect:

```
Json json = new Json(Models.builder()
		.factory(Contact.class, ContactModel::new)
		.build());
Contact contact = new Contact("John", "Von Doe");
String str = json.toString(contact);
System.out.println(str);
	// "John Von Doe"
Contact roundTrip = json.fromString(str, Contact.class);
assertEquals(roundTrip, contact);
```

If the data class is under your control and you always want to use a custom model with it, you can also use the `@Remodel` annotation and it will be automatically be picked up; if you also register a custom factory in the Models builder, that will take precedence over the model specified in `@Remodel`

```
@Value
@Builder
@Remodel(ContactModel.class)
public static class Contact {
	String firstName;
	String lastName;
}
```


A common need is to customize date representations in JSON, there is a built-in date formatting model factory that can be mapped to either java.util.Date or java.time.* classes.

```
var dateTimeFormat = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.FULL);
Json json = new Json(Models.builder()
		.factory(new DateFormatModelFactory(dateTimeFormat, ZonedDateTime.class))
		.factory(new DateFormatModelFactory(dateTimeFormat, Date.class))
		.build());
ZonedDateTime zdt = ZonedDateTime.parse("2000-01-01T00:00Z");
String str = json.toString(zdt);
System.out.println(str);
// "Saturday, January 1, 2000, 12:00:00 AM Z"
Date date = json.fromString(str, Date.class);
assertEquals(date.toInstant(), zdt.toInstant());
```

#### Annotations: declarative control over serialization and deserialization

While Djomo offers programmatic extension points via Models and Filters for complete control and customization of how data makes the journey from objects to JSON and back, it also offers a set of annotations that can be applied
to data classes and fields to perform common manipulations without having to code custom logic.  We already covered the `@Resolve` and `@Remodel` annotations above, that can be used to handle polymorphism and arbitrary structural changes.

One additional class-level annotation is provided, `@Order`, that can be used to specify the desired ordering of object fields in the json output.  Three field-level annotations can be used to control property visibility, naming, and nesting.

 - `@Ignore` can be applied to a field, getter, setter or record element to indicate it should not be serialized or deserialized
 - `@Property` can be applied to a field, getter, setter or record element to override how the property name appears when serializing, and to define acceptable aliases when deserializing a property
 - `@Embed` can be used to make the fields of a child object appear as fields of the parent object in JSON; this allows a more flattened JSON representation of a complex object model, and provides a way to capture arbitrary additional fields from JSON when the embedded field is a Map.
 
Here's an example showing these 4 additional annotations in use:

```
@Value
@Builder
public static class Sender {
	String firstName;
	String lastName;

	@Ignore
	public String getFullName() {
		return firstName + " " + lastName;
	}
}

@Value
@Builder
@Order({ "message-title", "message-body" })
public class Message {
	@Property("message-title")
	String title;
	@Property(value = "message-body", alias = "body")
	String body;
	@Embed
	Sender sender;
}

@Value
@Builder
public class Envelope {
	int id;
	@Embed
	Message message;
	@Embed
	Map metadata;
}

Json json = new Json();
Envelope envelope = Envelope.builder()
		.id(123)
		.message(Message.builder()
				.sender(Sender.builder()
						.firstName("John")
						.lastName("Doe")
						.build())
				.title("Hello World")
				.body("Is this thing on?")
				.build())
		.metadata(Map.of("spamScore", 0.75))
		.build();
String ser = json.toString(envelope);
System.out.println(ser);
	// output: {"id":123,"message-title":"Hello World","message-body":"Is this thing on?","firstName":"John","lastName":"Doe","spamScore":0.75}
Envelope roundTrip = json.fromString(ser, Envelope.class);
Assert.assertEquals(roundTrip, envelope);
```


#### Filters: customizing the parser and visitor

Now let's have a look at the more general purpose extension mechanism, filters.  Filters allow you to modify the behavior of Visitors and Parsers.  Let's use a FilterVisitor to log our progress as we serialize an object to json.  The BaseVisitorFilter base class implements Visitor with a default pass through for all methods, so you can just extend the method(s) of interest.


```
import com.bigcloud.djomo.base.BaseVisitorFilter;

List data = List.of(1, Map.of("a", "b", "c", "d"), 2);

new Json().toString(data, new BaseVisitorFilter() {
	@Override
	public <T> void visitObject(T object, ObjectModel<T> definition) {
		System.out.println("Start visit object " + object);
		super.visitObject(object, definition);
		System.out.println("End visit object " + object);
	}

	@Override
	public <T> void visitList(T list, ListModel<T> definition) {
		System.out.println("Start visit list " + list);
		super.visitList(list, definition);
		System.out.println("End visit list " + list);
	}

	@Override
	public void visitInt(int value) {
		System.out.println("visit int " + value);
		super.visitInt(value);
	}

	@Override
	public void visitString(CharSequence value) {
		System.out.println("visit string " + value);
		super.visitString(value);
	}

	@Override
	public void visitObjectField(Object name) {
		System.out.println("visit field " + name);
		super.visitObjectField(name);
	}
});
/* Prints out:
Start visit list [1, {c=d, a=b}, 2]
visit int 1
Start visit object {c=d, a=b}
visit field c
visit string d
visit field a
visit string b
End visit object {c=d, a=b}
visit int 2
End visit list [1, {c=d, a=b}, 2]
*/
```

The log output above shows the recursive nature of the call stack, where all the objects beneath a given node are visited before the parent node visit is complete.  This makes it easy to use local variables on the call stack to maintain filter state, which can be very efficient.

A ParserFilter allows similar customization of a parser, using a simple BaseParserFilter base class that by default passes through all parse methods:

```
import com.bigcloud.djomo.base.BaseParserFilter;
String str = "[1,{\"c\":\"d\",\"a\":\"b\"},2]";
json.fromString(str, new BaseParserFilter() {

	@Override
	public Object parseObject(ObjectModel model) {
		System.out.println("Parsing object " + model.getType());
		var obj = super.parseObject(model);
		System.out.println("Done Parsing object " + model.getType() + " " + obj);
		return obj;
	}

	@Override
	public Field parseObjectField(ObjectModel model, CharSequence field) {
		System.out.println("Parsing field " + field);
		return super.parseObjectField(model, field);
	}

	@Override
	public Object parseList(ListModel model) {
		System.out.println("Parsing list " + model.getType());
		var list = super.parseList(model);
		System.out.println("Done Parsing list " + model.getType() + " " + list);
		return list;
	}

	@Override
	public double parseDouble() {
		var i = super.parseDouble();
		System.out.println("Parsed double " + i);
		return i;
	}

	@Override
	public CharSequence parseString() {
		var s = super.parseString();
		System.out.println("Parsed string " + s);
		return s;
	}
});
/* prints out
Parsing list interface java.util.List
Parsed double 1.0
Parsing object class java.util.LinkedHashMap
Parsing field c
Parsed string d
Parsing field a
Parsed string b
Done Parsing object class java.util.LinkedHashMap {c=d, a=b}
Parsed double 2.0
Done Parsing list interface java.util.List [1, {c=d, a=b}, 2]
*/
```

There are common filters you might have use for, such as OmitNull filters that allows more compact serialization by omitting null valued fields and list items

```
import com.bigcloud.djomo.filter.visitors.OmitNullFieldVisitor;
import com.bigcloud.djomo.filter.visitors.OmitNullItemVisitor;
Map data = new HashMap();
data.put("a", "b");
data.put("c", null);
data.put("d", Arrays.asList(1, null, 2));
String str = json.toString(data);
System.out.println(str);
	// {"a":"b","c":null,"d":[1,null,2]}
str = json.toString(data, new OmitNullFieldVisitor(), new OmitNullItemVisitor());
System.out.println(str);
	// {"a":"b","d":[1,2]}
```

it is also possible to install filters at the time the Json is being built, so that all calls through that Json object will invoke those filters.  We could repeat the previous example with a permanently attached filter:

```
json = Json.builder().visit(new OmitNullFieldVisitor(), new OmitNullItemVisitor()).build();
String str = json.toString(data);
System.out.println(str);
	// {"a":"b","d":[1,2]}
```

##### Declarative Filters using annotations

The examples so far show how to pass a concrete filter into a parse or visit operation; the Model API also comes with a set of annotations that can be used to configure filters, and you can use the annotation processor to read and apply those filters.  A variation on the prior example, we use the class MyFilter to organize one or more visitors that we have defined with the @Visit or @Parse annotation:

```
import com.bigcloud.djomo.annotation.Visit;

@Visit(OmitNullFieldVisitor.class)
@Visit(OmitNullItemVisitor.class)
public class MyFilter{}

String str = json.toString(data, json.getAnnotationProcessor().visitorFilters(MyFilter.class));
System.out.println(str);
	// {"a":"b","d":[1,2]}
```

Or we can use the scan function of the json builder to pick up @Visit or @Parse annotations

```
json = Json.builder().scan(MyFilter.class).build();
str = json.toString(data);
System.out.println(str);
	// {"a":"b","d":[1,2]}
```

The AnnotationProcessor supports a simple form of dependency injection for filters, so that configuration options and application components can when necessary be passed down into filters that are managed by the djomo runtime.

Out of the box, filter constructor injection is supported for 

- a single Model or Class, whose value will come from the "type" attribute of the annotation
- Models, so that the filter can load arbitrary models for processing
- Strings and/or a String[] whose values will come from the "arg" attribute of the annotation

In addition, you can inject custom objects into the Json builder that will then be available for filter constructor injection, based on simple type matching.  For example, imagine a filter that expands data references by loading objects from an application DAO.

```
class Dao {
	Map<Long, String> items = new ConcurrentHashMap<>();

	public String getData(long id) {
		return items.get(id);
	}

	public void setData(long id, String data) {
		items.put(id, data);
	}
}

import com.bigcloud.djomo.api.visitors.LongVisitor;

class ExpandFilter implements LongVisitor {
	Dao dao;

	public ExpandFilter(Dao dao) {
		this.dao = dao;
	}

	@Override
	public void visitLong(long i, Visitor visitor) {
		visitor.visit(dao.getData(i));
	}

}

@Visit(ExpandFilter.class)
record Doc(String title, long[] refs) {}

Dao dao = new Dao();
dao.setData(1, "Hello");
dao.setData(2, "World");
Doc doc = new Doc("Greeting", new long[] { 1, 2 });
Json json = new Json();
String str = json.toString(doc);
System.out.println(str);
	// {"refs":[1,2],"title":"Greeting"}
json = json.builder().scan(Doc.class).inject(dao).build();
str = json.toString(doc);
System.out.println(str);
	// {"refs":["Hello","World"],"title":"Greeting"}

```


##### Field filters

A trio of common filters support common operations on fields during either visit or parse; field renaming, field including and field excluding.  These can be combined with a `type` to narrow the effect to specific classes.

```
import com.bigcloud.djomo.filter.parsers.ExcludeParser;
import com.bigcloud.djomo.filter.parsers.RenameParser;
import com.bigcloud.djomo.filter.visitors.ExcludeVisitor;
import com.bigcloud.djomo.filter.visitors.IncludeVisitor;
import com.bigcloud.djomo.filter.visitors.OmitNullFieldVisitor;
import com.bigcloud.djomo.filter.visitors.RenameVisitor;

public record Gadget(String name, Gear gear, Gauge gauge) {}

public record Gear(String name, Double value, Double radius) {}

public record Gauge(String name, Double value, Double max) {}

@Visit(value = IncludeVisitor.class, type = Gauge.class, arg = { "name", "value" })
@Visit(value = ExcludeVisitor.class, type = Gear.class, arg = "value")
@Visit(value = RenameVisitor.class, arg = { "name", "n" })
@Visit(OmitNullFieldVisitor.class)
@Parse(value = RenameParser.class, arg = { "n", "name" })
@Parse(value = ExcludeParser.class, type = Gauge.class, arg = "value")
public class GadgetFilters {}

Json json = Json.builder().scan(GadgetFilters.class).build();
Gadget gadget = new Gadget("gizmo", new Gear("spur", 13.7, 8.0), new Gauge("pressure", 15.0, 20.0));
String str = json.toString(gadget);
System.out.println(str);
	// {"gauge":{"n":"pressure","value":15.0},"gear":{"n":"spur","radius":8.0},"n":"gizmo"}
Gadget roundTrip = json.fromString(str, Gadget.class);
System.out.println(json.toString(roundTrip));
	// {"gauge":{"n":"pressure"},"gear":{"n":"spur","radius":8.0},"n":"gizmo"}
```

You might want to customize a parse or visit operation for a specific field in other ways, like transforming or limiting the data.  Several base classes are provided to support these use cases - in this example, we have an object with two fields, and we use field filters to limit the size of a list in one field, and reverse a string value in another field.

```
import com.bigcloud.djomo.api.Filters;
import com.bigcloud.djomo.filter.parsers.FieldParser;
import com.bigcloud.djomo.filter.visitors.FieldVisitor;
import com.bigcloud.djomo.filter.parsers.LimitParser;
import com.bigcloud.djomo.filter.visitors.LimitVisitor;

public static record Feed(String name, List<String> ids) {}
	
Feed feed = new Feed("Hello World", List.of("1", "2", "3", "4", "5", "6", "7"));
String str = json.toString(feed, 
	new FieldVisitor<Feed>("ids", new LimitVisitor(5)) {},
	new FieldVisitor<Feed>("name", Filters.visitString((s, v) -> v.visitString(new StringBuilder(s).reverse()))) {});
System.out.println(str);
	// {"ids":["1","2","3","4","5"],"name":"dlroW olleH"}
Feed roundTrip = json.fromString(str, Feed.class,
	new FieldParser<Feed>("ids", new LimitParser(3)) {},
	new FieldParser<Feed>("name", Filters.parseString(p -> new StringBuilder(p.parseString()).reverse())) {});
System.out.println(json.toString(roundTrip));
	// {"ids":["1","2","3"],"name":"Hello World"}
```

##### Transforming data with filters

You can also use filters to perform structural modifications to a data type, e.g. to serialize a java object with fields down to a plain string and back.  Supporting a full round trip of structural transformations requires symmetric parser and visitor filters; in this example we create those symmetric filters as classes, and attach them using annotations to a single interface to group them together.

```
@Value
@Builder
public class Contact {
	String firstName;
	String lastName;
}

@Parse(ContactParser.class)
@Visit(ContactVisitor.class)
public interface ContactFilters {}

public class ContactVisitor implements ObjectVisitor<Contact> {

	@Override
	public void visitObject(Contact contact, ObjectModel<Contact> model, Visitor visitor) {
		String fullName = contact.getFirstName();
		if (contact.getLastName() != null) {
			fullName = fullName + " " + contact.getLastName();
		}
		visitor.visitString(fullName);
	}
}

public class ContactParser implements ObjectParser<Contact> {

	@Override
	public Contact parseObject(ObjectModel<Contact> model, Parser parser) {
		String fullName = parser.parseString().toString();
		String[] nameParts = fullName.split("\\s+", 2);
		Contact.ContactBuilder builder = Contact.builder();
		builder.firstName(nameParts[0]);
		if (nameParts.length > 1) {
			builder.lastName(nameParts[1]);
		}
		return builder.build();
	}
}

Json json = new Json();
Contact contact = new Contact("John", "Von Doe");
String str = json.toString(contact);
System.out.println(str);
	// {"firstName":"John","lastName":"Von Doe"}
Contact roundTrip = json.fromString(str, Contact.class);
assertEquals(roundTrip, contact);
json = Json.builder()
			.scan(ContactFilters.class)
			.build();
str = json.toString(contact);
System.out.println(str);
	// "John Von Doe"
roundTrip = json.fromString(str, Contact.class);
assertEquals(roundTrip, contact);

```

##### Limiting filter scope by type and path

In the basic form, the annotations take as a value the class of the VisitorFilter or ParserFilter to be invoked.  You can also provide `type` and `path` elements to the annotations which will automatically combine the specified filter with a Type or Path filter to limit the scope in which the filter is applied.  In this example, we set up filters to exclude a field by name from a java class, only when it is found under a given path.  We also inject the simple class name as a field for some types.

```
import com.bigcloud.djomo.filter.visitors.ExcludeVisitor;
import com.bigcloud.djomo.filter.visitors.InjectVisitor;

public record Thing1(String name, String role) {}

public record Thing2(String name, String role) {}

@Visit(value = ExcludeVisitor.class, path = "$.staff..*", type = Thing2.class, arg = "role")
@Visit(value = InjectType.class, type = Thing1.class)
@Visit(value = InjectType.class, type = Thing2.class)
public interface FilterThings {}

public class InjectType extends InjectVisitor<Object> {
	public InjectType() {
		super("type");
	}

	@Override
	public Object value(Object obj) {
		return obj.getClass().getSimpleName();
	}
}

Map things = Map.of("head", new Thing1("Joe", "planning"),
		"officer", new Thing2("Jim", "executing"),
		"staff", List.of(new Thing1("Bob", "walking"),
				new Thing2("Bill", "talking"),
				new Thing1("Jane", "thinking"),
				new Thing2("Joan", "listening")));
Json json = Json.builder()
		.scan(FilterThings.class)
		.build();
String str = json.toString(things);
System.out.println(str);
	// {"head":{"type":"Thing1","name":"Joe","role":"planning"},"officer":{"type":"Thing2","name":"Jim","role":"executing"},"staff":[{"type":"Thing1","name":"Bob","role":"walking"},{"type":"Thing2","name":"Bill"},{"type":"Thing1","name":"Jane","role":"thinking"},{"type":"Thing2","name":"Joan"}]}

```

The `path` elements of the `@Visit` and `@Parse` annotations take JSONPath queries as defined by [RFC 9535](https://www.rfc-editor.org/rfc/rfc9535.html), limited to the subset of the standard that djomo supports.  Every query must begin with the root identifier `$`, followed by zero or more child or descendant segments.  Child segments drill down exactly one level, selecting a member name (`.name` or `['name']`), a wildcard (`[*]`, or its `.*` shorthand), a non-negative index (`[0]`), a slice (`[1:3]`, in which any of the start, end, and step parts may be omitted), or a union of these separated by commas (`[a, *]`).  Descendant segments drill down one or more levels: `..name`, `..*` (shorthand for `..[*]`), or `..[selector]`.  Quoted member names may use either single or double quotes with the standard's JSON-like escape sequences, and whitespace is tolerated around segments and inside bracketed selections.

Everything else in the standard is rejected with a `PathException` when the annotation is processed, so misconfigurations fail fast rather than silently matching nothing: filter selectors (`[?…]`), function expressions, negative indices and slice parameters, and djomo's legacy `**` descendant shorthand are all outside the supported subset.

Two behaviors differ from the legacy djomo path syntax.  First, the standard's descendant segment never selects its input node itself, it only drills down at least one level; to match a node *and* everything below it (the old `x.**` behavior), supply both patterns, e.g. `path = { "$.x", "$.x..*" }`.  Second, the root node itself is selected only by a bare `$` query, so a filter that rewrites the root object (such as `OmitNullFieldVisitor`) should be scoped with `path = "$"` if it should not also apply to nested objects.

#### Configuration: document limits, depth limits, and non-finite numbers

A `JsonConfig` captures the configuration for a Json instance, combining parser-side settings (`JsonParserConfig`) with writer-side settings (`JsonWriterConfig`). Two ready-made presets are provided:

- `JsonConfig.DEFAULT`, used by `new Json()` and `Json.builder()`; limits parsing to 64 million characters and 1000 levels of nesting, and throws an exception if NaN or Infinity values are encountered while writing
- `JsonConfig.UNBOUNDED`, an unbounded configuration for maximum speed with trusted input and output; no document size or depth limits are enforced, and NaN and Infinity values are written as null

The parser document limit counts characters read; parsing fails if the limit is exceeded, and a limit of `-1` disables it. Nesting depth is enforced by the `LimitDepthParser` and `LimitDepthVisitor` filters, which are included in the default configuration and can also be applied ad-hoc or via annotations like any other filter.

NaN and Infinity floating point values have no standard representation in JSON; the `NanOutputPolicy` writer setting controls how they are serialized:

 - `NAN_THROWS` (default): throws an exception; the strictest option, never silently loses data
 - `NAN_AS_NULL`: writes `null`, following javascript json serialization
 - `NAN_AS_STRING`: writes quoted `"NaN"` strings; valid json, but not widely supported by consumers
 - `NAN_AS_TOKEN`: writes bare `NaN` tokens, commonly supported in java and python toolchains but rejected by strict json parsers

These settings can be configured when building a Json:

```
Json json = new Json(new JsonConfig(
		new JsonParserConfig(1024 * 1024, new LimitDepthParser(64)),
		new JsonWriterConfig(NanOutputPolicy.NAN_AS_NULL, new LimitDepthVisitor(64))));

json = Json.builder()
		.docLimit(1024 * 1024)
		.nanOutputPolicy(NanOutputPolicy.NAN_AS_NULL)
		.build();
```

Relatedly, parsing values of type `Class` is restricted by default: the default `ClassModel` resolves no class names, so attempting to parse a class name from json fails. Register a `ClassModel` allowlist factory to enable deserialization of specific classes:

```
Models models = Models.builder()
		.factory(Class.class, ClassModel.allowing(Widget.class, Gadget.class))
		.build();
Json json = new Json(models);
Class<?> widgetClass = json.fromString("\"com.example.Widget\"", Class.class);
```

### djomo JAX-RS Provider

This tiny module allows you to plug in djomo as a provider of JSON reading and writing for JAX-RS applications.  It supports customization of Json and Model objects using a custom JAX-RS ContextResolver, and supports the use of @Visit and @Parse annotations from djomo on any JSON producing endpoint or entity.  It also includes an @Indent annotation to allow for pretty-printing responses.

To use the the providers, you should register these two classes with your JAX-RS application

```
com.bigcloud.djomo.rs.JsonBodyReader.class
com.bigcloud.djomo.rs.JsonBodyWriter.class
```

To customize the Json or Models used by the application, implement a custom ContextResolver<Json> and it will automatically be invoked to supply Json objects for reading and writing.  In this example, we customize the Models to resolve references to the Map interface with a ConcurrentHashMap, instead of the usual LinkedHashMap.  We also add an OmitNullFieldParser filter, since ConcurrentHashMaps don't accept null values.

```
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.Models;
import com.bigcloud.djomo.Resolver;
import com.bigcloud.djomo.filter.parsers.OmitNullFieldParser;

import jakarta.ws.rs.ext.ContextResolver;

public class JsonResolver implements ContextResolver<Json> {
	Json json = Json.builder()
			.models(Models.builder()
					.resolver(new Resolver.Substitute<Map, ConcurrentHashMap>() {})
					.build())
			.parse(new OmitNullFieldParser(Map.class))
			.build();

	@Override
	public Json getContext(Class<?> type) {
		return json;
	}
}

```

With no changes to your JAX-RS application code, the providers will automatically be invoked by the JAX-RS container to serialize responses and parse request bodies. You may apply @Visit and @Indent annotations on JAX-RS endpoint methods or response entities to customize how JSON is generated; request body parameters can carry the @Parse annotation to customize the parser.  In this way you can configure local transformations, as opposed to global transformations you may have specified in a custom Json ContextResolver as above.

In this example we have an endpoint whose input and output is a flattened representation of an object with a single string field and a list field; pretty printing is controlled by the caller.

```
public record Thing<T>(String name, List<T> elements) {}

import java.util.stream.Stream;

import com.bigcloud.djomo.api.ObjectModel;
import com.bigcloud.djomo.api.Visitor;
import com.bigcloud.djomo.api.visitors.ObjectVisitor;

public class ThingFlattener implements ObjectVisitor<Thing<?>> {

	@Override
	public void visitObject(Thing<?> obj, ObjectModel<Thing<?>> model, Visitor visitor) {
		visitor.visit( Stream.concat(Stream.of(obj.name()), obj.elements().stream()));
	}
}

import com.bigcloud.djomo.api.ObjectModel;
import com.bigcloud.djomo.api.Parser;
import com.bigcloud.djomo.api.parsers.ObjectParser;

public class ThingUnflattener implements ObjectParser<Thing<?>> {

	@Override
	public Thing<?> parseObject(ObjectModel<Thing<?>> model, Parser parser) {
		var list = parser.models().listModel.parse(parser);
		return new Thing(list.get(0).toString(), list.subList(1, list.size()));
	}
}


@Indent("  ")
interface Pretty {}

@POST
@Path("flatten")
@Consumes("application/json")
@Produces("application/json")
@Visit(ThingFlattener.class)
@Visit(OmitNullItemVisitor.class)
public Response flatten(@Parse(ThingUnflattener.class) Thing body, @QueryParam("pretty") boolean pretty) {
	var response = Response.ok();
	if (pretty) {
		response.entity(body, Pretty.class.getAnnotations());
	} else {
		response.entity(body);
	}
	return response.build();
}
```
