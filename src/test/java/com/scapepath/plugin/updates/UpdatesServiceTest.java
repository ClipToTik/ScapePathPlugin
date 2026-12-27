/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.updates;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import com.scapepath.plugin.transport.ScapePathTransport.UpdatesOutcome;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Before;
import org.junit.Test;

public class UpdatesServiceTest
{
	private Instant now = Instant.parse("2027-01-06T12:00:00Z");
	private String stored;
	private boolean messagesOn = true;
	private boolean syncOn = true;
	private final List<Long> asked = new ArrayList<>();
	private final List<Consumer<UpdatesOutcome>> waiting = new ArrayList<>();
	private final List<String> chat = new ArrayList<>();
	private UpdatesView shown;
	private UpdatesService service;

	@Before
	public void setUp()
	{
		service = newService();
		service.onConnection(true, null);
	}

	private UpdatesService newService()
	{
		final UpdatesService s = new UpdatesService(
			new NewsAnnouncer(() -> messagesOn, () -> stored, v -> stored = v), () -> now);
		s.start((hash, onResult) ->
		{
			if (!syncOn)
			{
				return false;
			}
			asked.add(hash);
			waiting.add(onResult);
			return true;
		}, v -> shown = v, chat::add);
		return s;
	}

	private void answer(UpdatesOutcome outcome)
	{
		waiting.remove(0).accept(outcome);
	}

	private static UpdatesOutcome news(String summary, String... ids)
	{
		final List<PluginUpdates.News> news = new ArrayList<>();
		for (String id : ids)
		{
			news.add(new PluginUpdates.News(id, "About " + id));
		}
		return UpdatesOutcome.success(new PluginUpdates(null, null, Collections.emptyList(), summary, news, null, 300));
	}

	private static UpdatesOutcome flipNews(String... ids)
	{
		final List<PluginUpdates.News> news = new ArrayList<>();
		for (String id : ids)
		{
			news.add(new PluginUpdates.News(id, "About " + id));
		}
		return UpdatesOutcome.success(new PluginUpdates(null, null, Collections.emptyList(), "Duel line",
			Collections.singletonList(new PluginUpdates.News("duel:1", "About the duel")),
			new PluginUpdates.Flips(Collections.emptyList(), Collections.emptyList(), news), 300));
	}

	@Test
	public void chatGetsAtMostOneLineEveryFifteenMinutes()
	{
		service.onTick(1);
		answer(flipNews("bought:a"));
		service.onTick(1);
		service.onTick(1);
		assertEquals(Collections.singletonList("About the duel"), chat);

		// A busy flipper: something new with every answer.
		String[] ids = {"bought:a"};
		for (int i = 0; i < 29; i++)
		{
			now = now.plusSeconds(30);
			service.onOffersSaved();
			service.onTick(1);
			ids = java.util.Arrays.copyOf(ids, ids.length + 1);
			ids[ids.length - 1] = "bought:" + i;
			answer(flipNews(ids));
			service.onTick(1);
		}
		assertEquals("quiet until the 15 minutes are over", 1, chat.size());
		now = now.plusSeconds(30);
		service.onTick(1);
		assertEquals("then one line for all of it", 2, chat.size());
		assertTrue(chat.get(1), chat.get(1).contains("what to sell for"));
		now = now.plusSeconds(3600);
		service.onTick(1);
		service.onTick(1);
		assertEquals("and never again", 2, chat.size());
	}

	@Test
	public void moreCurrentNewsThanEverStillIsNotRepeated()
	{
		final NewsAnnouncer announcer = new NewsAnnouncer(() -> true, () -> stored, v -> stored = v);
		final String[] ids = new String[150];
		java.util.Arrays.setAll(ids, i -> "bought:" + i);
		assertTrue(announcer.nextFlip(flipNews(ids).getUpdates()) != null);
		announcer.next(news(null, "duel:1").getUpdates());
		assertNull(announcer.nextFlip(flipNews(ids).getUpdates()));
	}

	@Test
	public void aSavedOfferBringsItsSellPriceSoon()
	{
		service.onTick(1);
		answer(news(null));
		service.onOffersSaved();
		now = now.plusSeconds(29);
		service.onTick(1);
		assertEquals("not constantly", 1, asked.size());
		now = now.plusSeconds(1);
		service.onTick(1);
		assertEquals(2, asked.size());
		// Saved while the question was out: that answer can't know about it.
		service.onOffersSaved();
		answer(news(null));
		now = now.plusSeconds(30);
		service.onTick(1);
		assertEquals(3, asked.size());
		answer(news(null));
		now = now.plusSeconds(299);
		service.onTick(1);
		assertEquals(3, asked.size());
	}

	@Test
	public void aSavedOfferNeverOverridesARetryWait()
	{
		service.onTick(1);
		answer(news(null));
		now = now.plusSeconds(300);
		service.onTick(1);
		answer(UpdatesOutcome.unavailable(600));
		service.onOffersSaved();
		now = now.plusSeconds(60);
		service.onTick(1);
		assertEquals(2, asked.size());
	}

	@Test
	public void asksOnLoginThenWaitsForTheRefreshTime()
	{
		service.onTick(1);
		service.onTick(1);
		assertEquals("one request at a time", 1, asked.size());
		assertEquals(UpdatesView.Status.LOADING, shown.getStatus());
		answer(news(null));
		assertEquals(UpdatesView.Status.READY, shown.getStatus());
		now = now.plusSeconds(299);
		service.onTick(1);
		assertEquals(1, asked.size());
		now = now.plusSeconds(1);
		service.onTick(1);
		assertEquals(2, asked.size());
	}

	@Test
	public void severalNewThingsMakeOneMessageAndAreNeverRepeated()
	{
		service.onTick(1);
		answer(news("You have a duel and 2 competitions.", "duel:1", "live:a", "live:b"));
		assertTrue("not until the next tick in game", chat.isEmpty());
		service.onTick(1);
		assertEquals(Collections.singletonList("You have a duel and 2 competitions."), chat);

		// After a restart, the same news says nothing.
		service = newService();
		service.onConnection(true, null);
		waiting.clear();
		service.onTick(1);
		answer(news("You have a duel and 2 competitions.", "duel:1", "live:a", "live:b"));
		service.onTick(1);
		assertEquals(1, chat.size());

		// One new thing speaks for itself.
		now = now.plusSeconds(900);
		service.onTick(1);
		answer(news("You have a duel and 2 competitions.", "duel:1", "live:a", "last-day:b"));
		service.onTick(1);
		assertEquals("About last-day:b", chat.get(1));
		assertEquals(2, chat.size());
	}

	@Test
	public void messagesCanBeSwitchedOff()
	{
		messagesOn = false;
		service.onTick(1);
		answer(news("s", "a", "b"));
		service.onTick(1);
		assertTrue(chat.isEmpty());
		assertNull("nothing counts as said", stored);
	}

	@Test
	public void rememberedNewsStaysBounded()
	{
		final NewsAnnouncer announcer = new NewsAnnouncer(() -> true, () -> stored, v -> stored = v);
		for (int i = 0; i < 700; i++)
		{
			announcer.next(news(null, "month", "n" + i).getUpdates());
		}
		assertEquals(NewsAnnouncer.MAX_REMEMBERED, stored.split(",").length);
		assertNull("news still current is never forgotten", announcer.next(news(null, "month").getUpdates()));
	}

	@Test
	public void anotherCharacterNeverSeesThisOnesStandings()
	{
		service.onTick(1);
		service.onTick(2);
		assertEquals(2, asked.size());
		answer(news("late answer for 1", "x", "y"));
		assertEquals(UpdatesView.Status.LOADING, shown.getStatus());
		answer(news("for 2", "x", "y"));
		service.onTick(2);
		assertEquals(Collections.singletonList("for 2"), chat);
	}

	@Test
	public void aFailureKeepsGoodStandingsAndBacksOff()
	{
		service.onTick(1);
		answer(UpdatesOutcome.unavailable(600));
		assertEquals(UpdatesView.Status.UNAVAILABLE, shown.getStatus());
		now = now.plusSeconds(599);
		service.onTick(1);
		assertEquals(1, asked.size());
		now = now.plusSeconds(1);
		service.onTick(1);
		answer(news(null));
		now = now.plusSeconds(300);
		service.onTick(1);
		answer(UpdatesOutcome.of(UpdatesOutcome.Kind.UNAVAILABLE));
		assertEquals(UpdatesView.Status.READY, shown.getStatus());
	}

	@Test
	public void saysWhenSyncIsOffOrTheCharacterIsNotLinked()
	{
		syncOn = false;
		service.onTick(1);
		assertEquals(UpdatesView.Status.SYNC_OFF, shown.getStatus());
		syncOn = true;
		service.onTick(1);
		answer(UpdatesOutcome.of(UpdatesOutcome.Kind.NOT_LINKED));
		assertEquals(UpdatesView.Status.NOT_LINKED, shown.getStatus());
	}

	@Test
	public void aSyncAsksEarlyButNotConstantly()
	{
		service.onTick(1);
		answer(news(null));
		service.onConnection(true, now);
		service.onTick(1);
		assertEquals("too soon", 1, asked.size());
		now = now.plus(Duration.ofSeconds(40));
		service.onConnection(true, now);
		service.onTick(1);
		assertEquals(2, asked.size());
	}

	@Test
	public void disconnectingForgetsEverythingAndStopsAsking()
	{
		service.onTick(1);
		service.onConnection(false, null);
		answer(news("s", "a", "b"));
		service.onTick(1);
		assertEquals(1, asked.size());
		assertNull(shown.getUpdates());
		assertTrue(chat.isEmpty());
	}
}
