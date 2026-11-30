package com.bigcloud.djomo.test;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.error.ModelException;
import com.bigcloud.djomo.filter.parsers.LimitDepthParser;
import com.bigcloud.djomo.filter.visitors.LimitDepthVisitor;

public class StressTests {
	@Test(expectedExceptions = ModelException.class)
	public void testParseDepth() throws IOException {
		char[] evilChars = new char[1000];
		Arrays.fill(evilChars, '[');
		Json.builder().parse(new LimitDepthParser(100)).build().fromString(new String(evilChars));
	}

	@Test(expectedExceptions = ModelException.class)
	public void testVisitDepth() throws IOException {
		List l = new ArrayList();
		l.add(l);
		new Json().toString(l, new LimitDepthVisitor(100));
	}

	@Test(expectedExceptions = ModelException.class)
	public void testEndlessString() throws IOException {
		Random random = new Random();
		IntStream trouble = IntStream.concat(IntStream.of('"'), IntStream.generate(() -> 'a'));
		var iter = trouble.iterator();
		var inputStream = new InputStream() {
			@Override
			public int read() {
				// Mask with 0xFF to ensure values are treated as unsigned bytes (0-255)
				// so a byte value of -1 isn't mistaken for EOF (-1)
				return iter.hasNext() ? (iter.nextInt() & 0xFF) : -1;
			}
		};
		new Json().read(inputStream, String.class);
	}

	@Test(expectedExceptions = ModelException.class)
	public void testEndlessControl() throws IOException {
		Random random = new Random();
		IntStream trouble = IntStream.generate(() -> 1);
		var iter = trouble.iterator();
		var inputStream = new InputStream() {
			@Override
			public int read() {
				// Mask with 0xFF to ensure values are treated as unsigned bytes (0-255)
				// so a byte value of -1 isn't mistaken for EOF (-1)
				return iter.hasNext() ? (iter.nextInt() & 0xFF) : -1;
			}
		};
		new Json().read(inputStream, Long.class);
	}

	@Test(expectedExceptions = ModelException.class)
	public void testEndlessNumber() throws IOException {
		Random random = new Random();
		IntStream trouble = IntStream.generate(() -> '1');
		var iter = trouble.iterator();
		var inputStream = new InputStream() {
			@Override
			public int read() {
				// Mask with 0xFF to ensure values are treated as unsigned bytes (0-255)
				// so a byte value of -1 isn't mistaken for EOF (-1)
				return iter.hasNext() ? (iter.nextInt() & 0xFF) : -1;
			}
		};
		Long val = new Json().read(inputStream, Long.class);
		System.out.println(val);
	}

	@Test(expectedExceptions = ModelException.class)
	public void testEndlessNumericString() throws IOException {
		Random random = new Random();
		IntStream trouble = IntStream.generate(() -> '1');
		var iter = trouble.iterator();
		var inputStream = new InputStream() {
			@Override
			public int read() {
				// Mask with 0xFF to ensure values are treated as unsigned bytes (0-255)
				// so a byte value of -1 isn't mistaken for EOF (-1)
				return iter.hasNext() ? (iter.nextInt() & 0xFF) : -1;
			}
		};
		String val = new Json().read(inputStream, String.class);
		System.out.println(val);
	}
}
