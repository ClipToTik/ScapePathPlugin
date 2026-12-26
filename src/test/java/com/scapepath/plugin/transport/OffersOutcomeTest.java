/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.transport;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.scapepath.plugin.transport.ScapePathTransport.OffersOutcome;
import com.scapepath.plugin.transport.ScapePathTransport.OffersOutcome.Kind;
import static org.junit.Assert.assertEquals;
import org.junit.Test;

/** What each answer from {@code POST /api/runelite/offers} means. */
public class OffersOutcomeTest
{
	private static Kind kind(int status, String body)
	{
		final JsonObject json = body == null ? null : new JsonParser().parse(body).getAsJsonObject();
		return OkHttpScapePathTransport.offersOutcome(status, json, 0).getKind();
	}

	@Test
	public void readsEveryAnswer()
	{
		assertEquals(Kind.SAVED, kind(200, "{\"ok\":true,\"result\":\"saved\"}"));
		assertEquals(Kind.PRO_REQUIRED, kind(200, "{\"ok\":true,\"result\":\"pro_required\"}"));
		assertEquals(Kind.INVALID, kind(400, null));
		assertEquals(Kind.INVALID, kind(413, null));
		assertEquals(Kind.UNAUTHORIZED, kind(401, null));
		assertEquals(Kind.NOT_SYNCED, kind(409, null));
		assertEquals(Kind.UNAVAILABLE, kind(503, null));
	}

	@Test
	public void aPageThatIsNotOursIsNoAnswer()
	{
		assertEquals(Kind.UNAVAILABLE, kind(200, null));
		assertEquals(Kind.UNAVAILABLE, kind(200, "{\"result\":null}"));
		assertEquals(Kind.UNAVAILABLE, kind(200, "{\"result\":{}}"));
	}

	@Test
	public void keepsTheRequestedWait()
	{
		final OffersOutcome o = OkHttpScapePathTransport.offersOutcome(429, null, 90);
		assertEquals(Kind.UNAVAILABLE, o.getKind());
		assertEquals(90, o.getRetryAfterSeconds());
	}
}
