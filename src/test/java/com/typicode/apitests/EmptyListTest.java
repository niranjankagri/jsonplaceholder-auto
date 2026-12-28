package com.typicode.apitests;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.expectThrows;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import com.sun.net.httpserver.HttpServer;
import com.typicode.api.APIUser;
import com.typicode.pojo.Post;
import com.typicode.pojo.User;

import io.restassured.RestAssured;

/**
 * Checks the framework itself: an empty list must fail TC-201, not pass it.
 * "Every post has an id" is also true for no posts at all, so without a separate check
 * the scenario would be green although not a single email was looked at.
 * The real API never answers like this, so a small local server does.
 */
public class EmptyListTest {

	// Path with query -> JSON body; everything else is answered with an empty list
	private final Map<String, String> answers = new ConcurrentHashMap<>();
	private HttpServer server;
	private String originalBaseUri;
	private APIUser apiUser;

	/** Starts the local server on a free port and points an own {@link APIUser} at it. */
	@BeforeClass
	public void startServer() throws IOException {
		answers.put("/posts?userId=1", "[{\"id\": 10, \"userId\": 1}]");
		answers.put("/comments?postId=10", "[{\"id\": 100, \"postId\": 10, \"email\": \"name@example.com\"}]");

		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			byte[] body = answers.getOrDefault(exchange.getRequestURI().toString(), "[]").getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();

		// APIUser changes the global RestAssured.baseURI, so it is put back in stopServer()
		originalBaseUri = RestAssured.baseURI;
		apiUser = new APIUser("http://localhost:" + server.getAddress().getPort());
		apiUser.initAssertUtil();
	}

	/** Puts the global base URL back and stops the server, also when a test failed. */
	@AfterClass(alwaysRun = true)
	public void stopServer() {
		RestAssured.baseURI = originalBaseUri;
		if(server != null) {
			server.stop(0);
		}
	}

	/** The control: with data, the same calls pass, so the failures below come from the empty lists. */
	@Test(description = "Posts and comments that exist are returned")
	public void listsWithDataPass() {
		List<Post> posts = apiUser.posts().getAllUserPosts(user(1));

		assertEquals(posts.size(), 1);
		assertEquals(apiUser.comments().getAllCommentOnPosts(posts).size(), 1);
		apiUser.getAssertUtil().throwAssertionOnFailure();
	}

	@Test(description = "A user without posts fails the scenario")
	public void noPostsFail() {
		AssertionError error = expectThrows(AssertionError.class, () -> apiUser.posts().getAllUserPosts(user(2)));

		assertTrue(error.getMessage().contains("User 2 should have at least one post"), error.getMessage());
	}

	/** The first post has a comment: the check must look at every post, not at the total. */
	@Test(description = "One post without comments fails the scenario, and the message names it")
	public void onePostWithoutCommentsFails() {
		AssertionError error = expectThrows(AssertionError.class,
				() -> apiUser.comments().getAllCommentOnPosts(Arrays.asList(post(10), post(11))));

		assertTrue(error.getMessage().contains("Post 11 should have at least one comment"), error.getMessage());
	}

	private static User user(int id) {
		User user = new User();
		user.setId(id);
		return user;
	}

	private static Post post(int id) {
		Post post = new Post();
		post.setId(id);
		return post;
	}
}
