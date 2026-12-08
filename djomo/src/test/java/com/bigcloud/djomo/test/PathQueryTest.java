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

import org.testng.Assert;
import org.testng.annotations.Test;

import com.bigcloud.djomo.path.FieldElement;
import com.bigcloud.djomo.path.ListElement;
import com.bigcloud.djomo.path.PathElement;
import com.bigcloud.djomo.path.PathException;
import com.bigcloud.djomo.path.PathQuery;
import com.bigcloud.djomo.path.PathSegment;
import com.bigcloud.djomo.path.RootElement;
import com.bigcloud.djomo.path.Selector;

/**
 * Conformance tests for the RFC 9535 JSONPath subset implemented by
 * {@link PathQuery}: canonical parsing and rendering, fail-fast rejection
 * of unsupported expressions, and selection semantics.
 *
 * @author Alex Vigdor
 *
 */
public class PathQueryTest {

	private static PathQuery parse(String path) {
		return PathQuery.parse(path);
	}

	private static void assertCanonical(String path, String canonical) {
		PathQuery query = parse(path);
		Assert.assertEquals(query.toString(), canonical, "canonical form of " + path);
	}

	private static void assertInvalid(String path) {
		Assert.assertThrows("expected rejection of " + path, PathException.class, () -> parse(path));
	}

	// ==== canonical form ====

	@Test
	public void testCanonicalRoot() {
		assertCanonical("$", "$");
	}

	@Test
	public void testCanonicalNames() {
		assertCanonical("$.a", "$.a");
		// the name shorthand and its quoted form are the same selector
		assertCanonical("$[\"a\"]", "$.a");
		assertCanonical("$['a']", "$.a");
		// a name that is not a valid member-name-shorthand stays bracketed,
		// without a dot (a bracketed child segment is not preceded by a dot)
		assertCanonical("$[\"a b\"]", "$[\"a b\"]");
	}

	@Test
	public void testCanonicalDescendant() {
		assertCanonical("$..a", "$..a");
		assertCanonical("$..[\"a\"]", "$..a");
		// a descendant segment is always preceded by a double dot
		assertCanonical("$..[\"a b\"]", "$..[\"a b\"]");
		// the base (bracketed) wildcard form is canonical
		assertCanonical("$..*", "$..[*]");
		assertCanonical("$..[*]", "$..[*]");
	}

	@Test
	public void testCanonicalIndexesAndSlices() {
		assertCanonical("$[0]", "$[0]");
		assertCanonical("$[1:3]", "$[1:3]");
		assertCanonical("$[1:3:2]", "$[1:3:2]");
		assertCanonical("$[5:]", "$[5:]");
		assertCanonical("$[:2]", "$[:2]");
		// all-omitted slice selects everything
		assertCanonical("$[:]", "$[:]");
	}

	@Test
	public void testCanonicalWildcards() {
		assertCanonical("$[*]", "$[*]");
		assertCanonical("$.*", "$[*]");
		assertCanonical("$.a[*]", "$.a[*]");
		assertCanonical("$.a.*", "$.a[*]");
	}

	@Test
	public void testCanonicalCombinations() {
		assertCanonical("$.a..b[*]", "$.a..b[*]");
		assertCanonical("$.a..b.*", "$.a..b[*]");
		// unions; whitespace around selectors is normalized away
		assertCanonical("$[0, 1]", "$[0, 1]");
		assertCanonical("$[0,1]", "$[0, 1]");
		assertCanonical("$[0 , 1 ]", "$[0, 1]");
	}

	@Test
	public void testCanonicalWhitespace() {
		// the standard permits optional blank space between segments...
		assertCanonical("$ [0]", "$[0]");
		assertCanonical("$.a .b", "$.a.b");
		// ...and djomo is lenient in tolerating it after a dot as well
		assertCanonical("$. a", "$.a");
	}

	@Test
	public void testCanonicalUnicode() {
		// a backslash-u escape for a member-name-shorthand-capable character renders
		// as the unquoted shorthand
		assertCanonical("$[\"\\u00e9\"]", "$." + "\u00e9");
		// a surrogate pair escape also renders as the unquoted shorthand
		assertCanonical("$[\"\\ud83d\\ude00\"]", "$." + "\ud83d\ude00");
		// a raw supplementary character in a string literal does too
		assertCanonical("$[\"" + "\ud83d\ude00" + "\"]", "$." + "\ud83d\ude00");
		// a non-shorthand name keeps its quotes, with escapes resolved
		assertCanonical("$[\"\\u00e9 a\"]", "$[\"\u00e9 a\"]");
	}

	@Test
	public void testCanonicalEscapesRoundTrip() {
		// a name with escapes is not a member-name-shorthand, so it renders
		// bracketed with the standard's escape sequences
		assertCanonical("$[\"a\\nb\"]", "$[\"a\\nb\"]");
		assertCanonical("$[\"a\\\\b\"]", "$[\"a\\\\b\"]");
		assertCanonical("$[\"a\\tb\"]", "$[\"a\\tb\"]");
		// the other quote need not be escaped on input, but the canonical
		// form uses double quotes, which must be escaped
		assertCanonical("$['a\"b']", "$[\"a\\\"b\"]");
	}

	// ==== fail-fast rejection of unsupported expressions ====

	@Test
	public void testRejectBadRoot() {
		assertInvalid("a");
		assertInvalid("abc");
		assertInvalid("**");
		assertInvalid("[-1]");
		assertInvalid("$a");
		assertInvalid("$@");
		assertInvalid("");
	}

	@Test
	public void testRejectNegativeIndicesAndSlices() {
		assertInvalid("$[-1]");
		assertInvalid("$[0:-1]");
		assertInvalid("$[-1:2]");
		assertInvalid("$[1:-2]");
		assertInvalid("$[1:2:-3]");
	}

	@Test
	public void testRejectFiltersAndFunctions() {
		assertInvalid("$[?x==1]");
		assertInvalid("$[?x]");
		assertInvalid("$[?@.a==1]");
		assertInvalid("$..[?x]");
	}

	@Test
	public void testRejectBadIntegers() {
		assertInvalid("$[01]");
		assertInvalid("$[-01]");
		assertInvalid("$[99999999999999999999]");
	}

	@Test
	public void testRejectUnterminated() {
		assertInvalid("$[\"abc");
		assertInvalid("$[\"abc\\");
		assertInvalid("$..");
		assertInvalid("$.");
		assertInvalid("$.a.");
		assertInvalid("$[1:2:3:4]");
	}

	@Test
	public void testRejectDotPlusBracket() {
		// a bracketed child segment must not follow a single dot per the
		// standard's child-segment production; only '..[' may
		assertInvalid("$.[" );
		assertInvalid("$.a.[*]");
		assertInvalid("$.a.[\"b\"]");
	}

	@Test
	public void testRejectBadSelectorContents() {
		assertInvalid("$[.]");
		assertInvalid("$[ ]");
		assertInvalid("$[0,,1]");
		assertInvalid("$[0,1");
		assertInvalid("$[\"a\"]b");
		assertInvalid("$[0]#");
	}

	@Test
	public void testRejectSurrogates() {
		// lone surrogates are not valid member names or string characters
		assertInvalid("$.a" + "\ud800");
		assertInvalid("$[\"" + "\ud800" + "\"]");
		assertInvalid("$[\"" + "\udc00" + "\"]");
		// ... and via backslash-u escapes, where a high surrogate must be followed
		// by a low surrogate escape
		assertInvalid("$[\"\\ud800\"]");
		assertInvalid("$[\"\\ud800x\"]");
		assertInvalid("$[\"\\udc00\"]");
	}

	@Test
	public void testRejectUnescapedControlCharacters() {
		assertInvalid("$[\"a\nb\"]");
		assertInvalid("$[\"a\tb\"]");
		assertInvalid("$[\"a\rb\"]");
		// an invalid escape character
		assertInvalid("$[\"\\q\"]");
	}

	@Test
	public void testSegmentLimit() {
		// a query with more than MAX_SEGMENTS segments is rejected
		assertInvalid("$" + ".a".repeat(PathQuery.MAX_SEGMENTS + 1));
		PathQuery max = parse("$" + ".a".repeat(PathQuery.MAX_SEGMENTS));
		Assert.assertEquals(max.size(), PathQuery.MAX_SEGMENTS);
	}

	// ==== structure ====

	@Test
	public void testStructure() {
		PathQuery query = parse("$.a..b[*]");
		Assert.assertEquals(query.size(), 3);
		PathSegment[] segments = query.segments();
		Assert.assertEquals(segments[0].kind(), PathSegment.Kind.CHILD);
		Assert.assertEquals(segments[1].kind(), PathSegment.Kind.DESCENDANT);
		Assert.assertEquals(segments[2].kind(), PathSegment.Kind.CHILD);
		Assert.assertEquals(segments[0].selectors()[0], new Selector.NameSelector("a"));
		Assert.assertEquals(segments[1].selectors()[0], new Selector.NameSelector("b"));
		Assert.assertEquals(segments[2].selectors()[0], Selector.WildcardSelector.INSTANCE);
		Assert.assertEquals(parse("$").size(), 0);

		PathQuery slice = parse("$[1:3]");
		Assert.assertEquals(slice.segments()[0].selectors()[0], new Selector.SliceSelector(1, 3, 1));
		Assert.assertEquals(parse("$[5:]").segments()[0].selectors()[0], new Selector.SliceSelector(5, null, 1));
		Assert.assertEquals(parse("$[:2]").segments()[0].selectors()[0], new Selector.SliceSelector(null, 2, 1));

		PathQuery union = parse("$[0, \"a\"]");
		PathSegment segment = union.segments()[0];
		Assert.assertEquals(segment.selectors().length, 2);
		Assert.assertEquals(segment.selectors()[0], new Selector.IndexSelector(0));
		Assert.assertEquals(segment.selectors()[1], new Selector.NameSelector("a"));
	}

	// ==== selection semantics ====

	private static RootElement root() {
		return new RootElement();
	}

	private static FieldElement field(PathElement parent, String name) {
		return new FieldElement(parent, name);
	}

	private static ListElement item(PathElement parent, int index) {
		ListElement element = new ListElement(parent);
		element.setIndex(index);
		return element;
	}

	@Test
	public void testMatchesRoot() {
		RootElement root = root();
		// a bare $ query selects the document root and nothing else
		Assert.assertTrue(parse("$").matches(root));
		Assert.assertFalse(parse("$.a").matches(root));
		Assert.assertFalse(parse("$.a..*").matches(root));
	}

	@Test
	public void testMatchesChild() {
		RootElement root = root();
		FieldElement a = field(root, "a");
		FieldElement b = field(a, "b");
		ListElement item0 = item(root, 0);
		Assert.assertTrue(parse("$.a").matches(a));
		Assert.assertFalse(parse("$.b").matches(a));
		// a child segment drills down exactly one level
		Assert.assertFalse(parse("$.a").matches(b));
		Assert.assertTrue(parse("$.a.b").matches(b));
		Assert.assertFalse(parse("$.a.c").matches(b));
		// selectors only select elements of the matching kind
		Assert.assertFalse(parse("$.a").matches(item0));
		Assert.assertFalse(parse("$[0]").matches(a));
		Assert.assertFalse(parse("$[1:3]").matches(a));
	}

	@Test
	public void testMatchesWildcard() {
		RootElement root = root();
		FieldElement a = field(root, "a");
		FieldElement b = field(a, "b");
		ListElement item0 = item(a, 0);
		// a wildcard selects the object members and array items of a node...
		Assert.assertTrue(parse("$.a.*").matches(b));
		Assert.assertTrue(parse("$.a.*").matches(item0));
		// ...but never the node itself
		Assert.assertFalse(parse("$.a.*").matches(a));
		Assert.assertFalse(parse("$.a[*]").matches(a));
		// a child wildcard selects exactly one level down
		Assert.assertTrue(parse("$[*]").matches(a));
		Assert.assertTrue(parse("$.a[*]").matches(item0));
		// ...and never a node deeper than one level
		Assert.assertFalse(parse("$[*]").matches(item0));
	}

	@Test
	public void testMatchesDescendant() {
		RootElement root = root();
		FieldElement x = field(root, "x");
		FieldElement y = field(x, "y");
		FieldElement z = field(y, "z");
		FieldElement other = field(root, "other");
		// a descendant segment selects the named children of the root itself
		// (the input node is visited), per the standard's examples
		Assert.assertTrue(parse("$..x").matches(x));
		// ...but never a node's own position in its own path
		Assert.assertFalse(parse("$.x..*").matches(x));
		// ...and it selects all deeper descendants
		Assert.assertTrue(parse("$.x..*").matches(y));
		Assert.assertTrue(parse("$.x..*").matches(z));
		// a node not under x is not a descendant of x
		Assert.assertFalse(parse("$.x..*").matches(other));
		// ..[0] selects index-0 items at any depth
		FieldElement a = field(root, "a");
		ListElement a0 = item(a, 0);
		ListElement a1 = item(a, 1);
		ListElement a2 = item(a, 2);
		ListElement a2_0 = item(a2, 0);
		Assert.assertTrue(parse("$..[0]").matches(a0));
		Assert.assertFalse(parse("$..[0]").matches(a1));
		// a nested list item at index 0 is a descendant at index 0
		Assert.assertTrue(parse("$..[0]").matches(a2_0));
	}

	@Test
	public void testMatchesNestedDescendant() {
		// per the standard's descendant-segment examples:
		// for a = [5, 3, [{"j":4}, {"k":6}]],
		//   $..[0] selects $['a'][0] and $['a'][2][0]
		//   $..[*] selects all values except the input value itself
		RootElement root = root();
		FieldElement a = field(root, "a");
		ListElement a2 = item(a, 2);
		FieldElement j = field(a2, "j");
		Assert.assertFalse(parse("$..[0]").matches(a2));
		Assert.assertTrue(parse("$..[0]").matches(item(a2, 0)));
		Assert.assertFalse(parse("$..[1]").matches(item(a2, 0)));
		Assert.assertTrue(parse("$..*").matches(a));
		Assert.assertTrue(parse("$..*").matches(j));
		Assert.assertFalse(parse("$..*").matches(root()));
	}

	@Test
	public void testMatchesIndexesAndSlices() {
		RootElement root = root();
		ListElement i0 = item(root, 0);
		ListElement i1 = item(root, 1);
		ListElement i2 = item(root, 2);
		ListElement i3 = item(root, 3);
		ListElement i4 = item(root, 4);
		ListElement i5 = item(root, 5);
		ListElement i6 = item(root, 6);
		Assert.assertTrue(parse("$[0]").matches(i0));
		Assert.assertFalse(parse("$[0]").matches(i1));
		// 1:3 (step defaults to 1) selects indices 1 and 2
		PathQuery s13 = parse("$[1:3]");
		Assert.assertFalse(s13.matches(i0));
		Assert.assertTrue(s13.matches(i1));
		Assert.assertTrue(s13.matches(i2));
		Assert.assertFalse(s13.matches(i3));
		// 1:5:2 selects indices 1 and 3
		PathQuery s152 = parse("$[1:5:2]");
		Assert.assertFalse(s152.matches(i0));
		Assert.assertTrue(s152.matches(i1));
		Assert.assertFalse(s152.matches(i2));
		Assert.assertTrue(s152.matches(i3));
		Assert.assertFalse(s152.matches(i4));
		// 5: selects indices 5 and up
		PathQuery s5 = parse("$[5:]");
		Assert.assertFalse(s5.matches(i4));
		Assert.assertTrue(s5.matches(i5));
		Assert.assertTrue(s5.matches(i6));
		// :2 selects indices 0 and 1
		PathQuery s_2 = parse("$[:2]");
		Assert.assertTrue(s_2.matches(i0));
		Assert.assertTrue(s_2.matches(i1));
		Assert.assertFalse(s_2.matches(i2));
		// a step of zero selects no items, per the standard
		PathQuery s0 = parse("$[1:3:0]");
		Assert.assertFalse(s0.matches(i1));
	}

	@Test
	public void testMatchesNestedIndex() {
		RootElement root = root();
		FieldElement a = field(root, "a");
		ListElement a0 = item(a, 0);
		FieldElement b = field(a0, "b");
		ListElement b0 = item(b, 0);
		Assert.assertTrue(parse("$.a[0]").matches(a0));
		Assert.assertFalse(parse("$.a[1]").matches(a0));
		Assert.assertTrue(parse("$.a[0].b[0]").matches(b0));
		Assert.assertFalse(parse("$.a[0].b[1]").matches(b0));
	}

	@Test
	public void testMatchesUnions() {
		RootElement root = root();
		ListElement i0 = item(root, 0);
		ListElement i1 = item(root, 1);
		ListElement i2 = item(root, 2);
		FieldElement a = field(root, "a");
		// each selector contributes; a node matching any is selected
		PathQuery indices = parse("$[0, 1]");
		Assert.assertTrue(indices.matches(i0));
		Assert.assertTrue(indices.matches(i1));
		Assert.assertFalse(indices.matches(i2));
		// a union may mix selector kinds
		PathQuery mixed = parse("$.a[\"b\", 0]");
		Assert.assertTrue(mixed.matches(field(a, "b")));
		Assert.assertTrue(mixed.matches(item(a, 0)));
		Assert.assertFalse(mixed.matches(item(a, 1)));
	}

}
