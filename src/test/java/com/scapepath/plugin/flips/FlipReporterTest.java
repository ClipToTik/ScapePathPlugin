/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.flips;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.scapepath.plugin.game.FakeGameStateAccessor;
import com.scapepath.plugin.transport.ScapePathTransport.OffersOutcome;
import com.scapepath.plugin.transport.ScapePathTransport.OffersOutcome.Kind;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.runelite.api.GrandExchangeOffer;
import net.runelite.api.GrandExchangeOfferState;
import static net.runelite.api.GrandExchangeOfferState.BOUGHT;
import static net.runelite.api.GrandExchangeOfferState.BUYING;
import static net.runelite.api.GrandExchangeOfferState.CANCELLED_BUY;
import static net.runelite.api.GrandExchangeOfferState.EMPTY;
import static net.runelite.api.GrandExchangeOfferState.SELLING;
import static net.runelite.api.GrandExchangeOfferState.SOLD;
import net.runelite.api.widgets.Widget;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import org.junit.Before;
import org.junit.Test;

public class FlipReporterTest
{
	private static final int SHARK = 385;
	private static final long A = 42L;
	private static final long B = 43L;

	private final FakeGameStateAccessor game = new FakeGameStateAccessor().loggedIn("Zezima", 301, 0, A);
	private final List<String> sent = new ArrayList<>();
	private final List<String> histories = new ArrayList<>();
	private final List<Consumer<OffersOutcome>> answers = new ArrayList<>();
	private final List<Boolean> pro = new ArrayList<>();
	private Instant now = Instant.parse("2026-12-26T12:00:00Z");
	private boolean on = true;
	private boolean connected = true;
	private int syncs;
	private int saves;
	private final FlipReporter r = new FlipReporter(game, () -> on, () -> now);

	@Before
	public void start()
	{
		r.start((json, onResult) ->
		{
			if (!connected)
			{
				return false;
			}
			sent.add(json);
			answers.add(onResult);
			return true;
		}, (json, onResult) ->
		{
			if (!connected)
			{
				return false;
			}
			histories.add(json);
			answers.add(onResult);
			return true;
		}, () -> syncs++, pro::add, () -> saves++);
	}

	/* ------------------------------ the request ------------------------------ */

	@Test
	public void sendsExactlyWhatTheWebsiteExpects()
	{
		offer(0, BUYING, 4000, 3_180_000);
		offer(2, EMPTY, 0, 0);
		tickAfter(5);
		final String session = json(0).get("session").getAsString();
		assertTrue(session, session.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"));
		assertEquals("{\"schemaVersion\":1,\"accountHash\":\"42\",\"session\":\"" + session + "\",\"offers\":["
			+ "{\"seq\":1,\"slot\":0,\"state\":\"BUYING\",\"itemId\":385,\"price\":800,\"totalQuantity\":10000,"
			+ "\"quantity\":4000,\"spent\":3180000},"
			+ "{\"seq\":2,\"slot\":2,\"state\":\"EMPTY\"}]}", sent.get(0));
	}

	@Test
	public void theSessionIsNewEachStartAndSeqNeverGoesBack()
	{
		offer(0, BUYING, 0, 0);
		tickAfter(5);
		answer(Kind.SAVED);
		offer(0, BOUGHT, 10_000, 8_000_000);
		tickAfter(5);
		answer(Kind.SAVED);
		assertEquals("2:BOUGHT:10000", offers(1));
		assertEquals(json(0).get("session"), json(1).get("session"));

		start();
		offer(0, EMPTY, 0, 0);
		tickAfter(5);
		assertEquals("1:EMPTY", offers(2));
		assertNotEquals(json(0).get("session"), json(2).get("session"));
	}

	@Test
	public void anOfferTheWebsiteWouldRefuseIsNeverQueued()
	{
		offer(0, BUYING, 5, 0);
		offer(9, BUYING, 0, 0);
		offer(1, BUYING, 10_001, 5);
		tickAfter(60);
		assertTrue(sent.isEmpty());
	}

	@Test
	public void moreThanOneRequestHoldsGoesOutInOrder()
	{
		for (int i = 0; i < 40; i++)
		{
			offer(0, BUYING, 0, 0);
			offer(0, EMPTY, 0, 0);
		}
		tickAfter(5);
		answer(Kind.SAVED);
		tickAfter(5);
		assertEquals(64, array(0).size());
		assertEquals(16, array(1).size());
		assertEquals(65, array(1).get(0).getAsJsonObject().get("seq").getAsLong());
	}

	/* ------------------------------ logging in ------------------------------ */

	@Test
	public void loginDoesNotReportTheSlotsTheClientClears()
	{
		game.loggedOut();
		for (int slot = 0; slot < 8; slot++)
		{
			offer(slot, EMPTY, 0, 0);
		}
		// The real offers arrive before the game says whose they are.
		offer(3, BUYING, 4000, 3_180_000);
		r.onTick();
		game.loggedIn("Zezima", 301, 0, A);
		tickAfter(0);
		tickAfter(5);
		assertEquals(1, sent.size());
		assertEquals("1:BUYING:4000", offers(0));
	}

	@Test
	public void aCollectedOfferIsReportedEmpty()
	{
		offer(0, EMPTY, 0, 0);
		tickAfter(4);
		assertTrue(sent.isEmpty());
		tickAfter(1);
		assertEquals("1:EMPTY", offers(0));
		assertEquals(0, saves);
		answer(Kind.SAVED);
		assertEquals("the panel asks for its sell price", 1, saves);
	}

	/* ------------------------------ what is queued ------------------------------ */

	@Test
	public void partialFillsAreCutToTheNewestAndPaced()
	{
		offer(0, BUYING, 0, 0);
		offer(0, BUYING, 1000, 800_000);
		offer(0, BUYING, 2000, 1_600_000);
		tickAfter(5);
		// The first report of 0 stays: it is what makes this a new offer.
		assertEquals("1:BUYING:0 2:BUYING:2000", offers(0));
		answer(Kind.SAVED);

		offer(0, BUYING, 3000, 2_400_000);
		tickAfter(10);
		offer(0, BUYING, 4000, 3_200_000);
		tickAfter(19);
		assertEquals(1, sent.size());
		tickAfter(1);
		assertEquals("3:BUYING:4000", offers(1));
	}

	@Test
	public void finishingSendsSoonerThanFilling()
	{
		offer(0, BUYING, 1000, 800_000);
		tickAfter(5);
		answer(Kind.SAVED);
		offer(0, BUYING, 2000, 1_600_000);
		offer(0, BOUGHT, 10_000, 8_000_000);
		tickAfter(5);
		assertEquals("2:BOUGHT:10000", offers(1));
	}

	@Test
	public void aCancelledOfferKeepsWhatWasBought()
	{
		offer(0, BUYING, 1000, 800_000);
		offer(0, CANCELLED_BUY, 1000, 800_000);
		offer(0, EMPTY, 0, 0);
		tickAfter(5);
		assertEquals("1:CANCELLED_BUY:1000 2:EMPTY", offers(0));
	}

	@Test
	public void theSameOfferPlacedTwiceIsTwoOffers()
	{
		for (int i = 0; i < 2; i++)
		{
			offer(0, BUYING, 0, 0);
			offer(0, BOUGHT, 10_000, 8_000_000);
			offer(0, EMPTY, 0, 0);
		}
		tickAfter(5);
		assertEquals("1:BUYING:0 2:BOUGHT:10000 3:EMPTY 4:BUYING:0 5:BOUGHT:10000 6:EMPTY", offers(0));
	}

	@Test
	public void buysAndSalesOfOneItemKeepTheirOrder()
	{
		offer(0, BUYING, 100, 80_000);
		offer(1, SELLING, 100, 90_000);
		offer(0, BUYING, 200, 160_000);
		offer(1, SOLD, 10_000, 9_000_000);
		tickAfter(5);
		assertEquals("1:BUYING:100 2:SELLING:100 3:BUYING:200 4:SOLD:10000", offers(0));
	}

	/* ------------------------------ answers ------------------------------ */

	@Test
	public void noAnswerSendsTheVerySameRequestAgainBeforeAnythingNewer()
	{
		offer(0, BUYING, 1000, 800_000);
		tickAfter(5);
		offer(0, BOUGHT, 10_000, 8_000_000);
		tickAfter(60);
		assertEquals("one request at a time", 1, sent.size());

		answer(Kind.UNAVAILABLE);
		tickAfter(29);
		assertEquals(1, sent.size());
		tickAfter(1);
		assertEquals(sent.get(0), sent.get(1));
		answer(Kind.UNAVAILABLE);
		tickAfter(59);
		assertEquals("waits longer each time", 2, sent.size());
		tickAfter(1);
		assertEquals(sent.get(0), sent.get(2));

		answer(Kind.SAVED);
		tickAfter(5);
		assertEquals("2:BOUGHT:10000", offers(3));
	}

	@Test
	public void waitsAsLongAsTheWebsiteAsks()
	{
		offer(0, BUYING, 1000, 800_000);
		tickAfter(5);
		last().accept(OffersOutcome.unavailable(120));
		tickAfter(119);
		assertEquals(1, sent.size());
		tickAfter(1);
		assertEquals(sent.get(0), sent.get(1));
	}

	@Test
	public void aRefusedRequestIsNeverRepeated()
	{
		offer(0, BUYING, 1000, 800_000);
		tickAfter(5);
		answer(Kind.INVALID);
		tickAfter(3600);
		assertEquals(1, sent.size());
	}

	@Test
	public void anUnknownCharacterIsSyncedFirst()
	{
		offer(0, BUYING, 1000, 800_000);
		tickAfter(5);
		answer(Kind.NOT_SYNCED);
		assertEquals(1, syncs);
		tickAfter(30);
		assertEquals(sent.get(0), sent.get(1));
	}

	@Test
	public void withoutProItSaysSoAndWaitsAnHour()
	{
		offer(0, BUYING, 1000, 800_000);
		tickAfter(5);
		answer(Kind.PRO_REQUIRED);
		assertEquals("[true]", pro.toString());

		offer(1, BOUGHT, 10_000, 8_000_000);
		tickAfter(3599);
		r.onLogout();
		assertEquals(1, sent.size());
		tickAfter(1);
		// The refused reports are gone; only the newer one is asked about.
		assertEquals("2:BOUGHT:10000", offers(1));
		answer(Kind.SAVED);
		assertEquals("[true, false]", pro.toString());
	}

	@Test
	public void disconnectingForgetsTheProAnswer()
	{
		offer(0, BUYING, 1000, 800_000);
		tickAfter(5);
		answer(Kind.PRO_REQUIRED);
		r.reset();
		assertEquals("[true, false]", pro.toString());
		offer(0, BUYING, 2000, 1_600_000);
		tickAfter(30);
		assertEquals(2, sent.size());
	}

	@Test
	public void aRevokedLinkOrNoLinkDropsEverything()
	{
		offer(0, BUYING, 1000, 800_000);
		tickAfter(5);
		answer(Kind.UNAUTHORIZED);
		connected = false;
		offer(0, BUYING, 2000, 1_600_000);
		tickAfter(60);
		connected = true;
		tickAfter(3600);
		assertEquals(1, sent.size());
	}

	/* ------------------------------ whose offers ------------------------------ */

	@Test
	public void anotherAccountNeverGetsTheseOffers()
	{
		offer(0, BUYING, 1000, 800_000);
		tickAfter(5);
		offer(1, BOUGHT, 10_000, 8_000_000);
		game.loggedOut();
		r.onLogout();
		answer(Kind.UNAVAILABLE);

		offer(5, SELLING, 7, 6_000);
		game.loggedIn("Alt", 301, 0, B);
		tickAfter(60);
		tickAfter(60);
		assertEquals(2, sent.size());
		assertEquals("43", json(1).get("accountHash").getAsString());
		assertEquals("SELLING:7", offers(1).split(":", 2)[1]);
	}

	@Test
	public void aLateAnswerForTheOldAccountDoesNotTouchTheNewOne()
	{
		offer(0, BUYING, 1000, 800_000);
		tickAfter(5);
		game.loggedOut();
		r.onLogout();
		game.loggedIn("Alt", 301, 0, B);
		offer(0, BUYING, 5, 4_000);
		tickAfter(60);
		assertEquals("still one request at a time", 1, sent.size());
		answer(Kind.UNAUTHORIZED);
		tickAfter(0);
		assertEquals("43", json(1).get("accountHash").getAsString());
		assertEquals("2:BUYING:5", offers(1));
	}

	@Test
	public void loggingOutSendsWhatIsWaitingAsItsOwnAccount()
	{
		offer(0, BOUGHT, 10_000, 8_000_000);
		r.onTick();
		game.loggedOut();
		r.onLogout();
		assertEquals("42", json(0).get("accountHash").getAsString());
		assertEquals("1:BOUGHT:10000", offers(0));
	}

	@Test
	public void temporaryWorldsAreSkipped()
	{
		game.temporaryWorld(true);
		offer(0, BUYING, 1000, 800_000);
		tickAfter(60);
		r.onHop();
		game.temporaryWorld(false);
		tickAfter(60);
		assertTrue(sent.isEmpty());
	}

	@Test
	public void nothingIsSentWhileOffAndTurningItOffDropsWhatWaits()
	{
		on = false;
		offer(0, BUYING, 1000, 800_000);
		tickAfter(60);
		r.onLogout();
		on = true;
		tickAfter(60);
		assertTrue(sent.isEmpty());

		offer(0, BUYING, 1000, 800_000);
		on = false;
		tickAfter(60);
		on = true;
		tickAfter(60);
		assertTrue(sent.isEmpty());
	}

	/* ------------------------------ slots that were already there ------------------------------ */

	@Test
	public void startingWhileLoggedInReportsEverySlotOnce()
	{
		game.offers(slot(BUYING, 4000, 3_180_000), slot(EMPTY, 0, 0), slot(SOLD, 10_000, 9_000_000));
		tickAfter(0);
		tickAfter(5);
		assertEquals("1:BUYING:4000 2:EMPTY 3:SOLD:10000", offers(0));
		answer(Kind.SAVED);
		tickAfter(60);
		assertEquals(1, sent.size());
	}

	@Test
	public void turningItOnReportsEverySlotOnceEachTime()
	{
		on = false;
		game.offers(slot(BUYING, 4000, 3_180_000));
		tickAfter(60);
		assertTrue(sent.isEmpty());
		for (int i = 0; i < 2; i++)
		{
			on = true;
			tickAfter(0);
			tickAfter(5);
			answer(Kind.SAVED);
			tickAfter(60);
			assertEquals(i + 1, sent.size());
			assertTrue(offers(i), offers(i).endsWith(":BUYING:4000"));
			on = false;
			tickAfter(1);
		}
	}

	@Test
	public void aSlotTheClientAlreadyReportedIsNotRepeated()
	{
		game.offers(slot(BUYING, 4000, 3_180_000));
		offer(0, BUYING, 4000, 3_180_000);
		tickAfter(5);
		tickAfter(5);
		assertEquals("1:BUYING:4000", offers(0));
	}

	@Test
	public void loggingInOrHoppingLeavesItToTheClient()
	{
		// They look empty until the client has reported them, and that isn't a collected offer.
		game.loggedOut().offers(slot(EMPTY, 0, 0));
		r.onLogin();
		game.loggedIn("Zezima", 301, 0, A);
		tickAfter(60);
		tickAfter(60);
		assertTrue(sent.isEmpty());

		start();
		r.onHop();
		tickAfter(60);
		tickAfter(60);
		assertTrue(sent.isEmpty());
	}

	@Test
	public void linkingLaterStillReportsTheSlots()
	{
		connected = false;
		game.offers(slot(BUYING, 4000, 3_180_000));
		tickAfter(5);
		tickAfter(60);
		assertTrue(sent.isEmpty());
		connected = true;
		tickAfter(5);
		tickAfter(30); // a filling offer is paced
		assertEquals(1, sent.size());
		assertTrue(offers(0), offers(0).endsWith(":BUYING:4000"));
	}

	@Test
	public void slotsOnATemporaryWorldAreNotReported()
	{
		game.temporaryWorld(true).offers(slot(BUYING, 4000, 3_180_000));
		tickAfter(60);
		tickAfter(60);
		assertTrue(sent.isEmpty());
	}

	/* ------------------------------ the history tab ------------------------------ */

	@Test
	public void sendsTheHistoryExactlyAsTheWebsiteExpects()
	{
		openHistory(SALE, PURCHASE);
		assertEquals("[{\"schemaVersion\":1,\"accountHash\":\"42\",\"trades\":["
			+ "{\"side\":\"SELL\",\"itemId\":22983,\"quantity\":7,\"gp\":51100000},"
			+ "{\"side\":\"BUY\",\"itemId\":22983,\"quantity\":7,\"gp\":53210605}]}]", histories.toString());
	}

	@Test
	public void theHistoryIsSentAgainOnlyWhenItChanged()
	{
		openHistory(PURCHASE);
		answer(Kind.SAVED);
		openHistory(PURCHASE);
		assertEquals(1, histories.size());
		openHistory(SALE, PURCHASE);
		assertEquals(2, histories.size());
	}

	@Test
	public void aRefusedHistoryIsNeverRepeated()
	{
		openHistory(PURCHASE);
		answer(Kind.INVALID);
		openHistory(PURCHASE);
		tickAfter(3600);
		assertEquals(1, histories.size());
	}

	@Test
	public void anUnreadableHistoryIsNotSent()
	{
		openHistory(PURCHASE, HistoryTabTest.row("Sold:", 385, 1, "?"));
		openHistory();
		assertTrue(histories.isEmpty());
	}

	@Test
	public void aHistoryNobodyAnsweredGoesOutAgainWithoutHoldingUpOffers()
	{
		openHistory(PURCHASE);
		answer(Kind.UNAVAILABLE);
		offer(0, BUYING, 1000, 800_000);
		tickAfter(5);
		assertEquals(1, sent.size());
		tickAfter(60);
		assertEquals("one request at a time", 1, histories.size());
		answer(Kind.SAVED);
		tickAfter(0);
		assertEquals(2, histories.size());
		assertEquals(histories.get(0), histories.get(1));
		answer(Kind.NOT_SYNCED);
		assertEquals(1, syncs);
	}

	@Test
	public void aNewerHistoryReplacesTheOneStillOut()
	{
		openHistory(PURCHASE);
		openHistory(SALE, PURCHASE);
		assertEquals(1, histories.size());
		answer(Kind.SAVED);
		tickAfter(0);
		assertEquals(2, histories.size());
		assertTrue(histories.get(1).contains("SELL"));
	}

	@Test
	public void withoutProTheHistoryAlsoWaitsAnHour()
	{
		openHistory(PURCHASE);
		answer(Kind.PRO_REQUIRED);
		assertEquals("[true]", pro.toString());
		openHistory(PURCHASE);
		offer(0, BUYING, 1000, 800_000);
		tickAfter(3599);
		assertEquals(1, histories.size());
		assertTrue(sent.isEmpty());
		tickAfter(1);
		answer(Kind.SAVED);
		assertEquals("[true, false]", pro.toString());
		tickAfter(0);
		assertEquals("it was dropped, not saved, so it is sent again", 2, histories.size());
	}

	@Test
	public void theHistoryNeedsTheSwitchAndANormalWorld()
	{
		on = false;
		openHistory(PURCHASE);
		on = true;
		game.tradeHistory();
		tickAfter(60);
		game.temporaryWorld(true);
		openHistory(PURCHASE);
		game.tradeHistory();
		game.temporaryWorld(false);
		tickAfter(60);
		assertTrue(histories.isEmpty());
	}

	@Test
	public void anotherAccountNeverGetsThisHistory()
	{
		openHistory(PURCHASE);
		answer(Kind.UNAVAILABLE);
		game.loggedOut();
		r.onLogout();
		r.onLogin();
		game.loggedIn("Alt", 301, 0, B).tradeHistory();
		tickAfter(3600);
		assertEquals(1, histories.size());
		openHistory(PURCHASE);
		assertTrue(histories.get(1), histories.get(1).contains("\"accountHash\":\"43\""));
	}

	@Test
	public void turningItOnWithTheTabOpenReadsIt()
	{
		on = false;
		openHistory(PURCHASE);
		assertTrue(histories.isEmpty());
		on = true;
		tickAfter(1);
		assertEquals(1, histories.size());
	}

	/* ------------------------------ helpers ------------------------------ */

	private static final Widget[] PURCHASE = HistoryTabTest.row("Bought:", HistoryTabTest.HYDRA_LEATHER, 7,
		HistoryTabTest.price(53_210_605, 0, 7));
	private static final Widget[] SALE = HistoryTabTest.row("Sold:", HistoryTabTest.HYDRA_LEATHER, 7,
		HistoryTabTest.price(51_100_000, 1_022_000, 7));

	private void openHistory(Widget[]... rows)
	{
		game.tradeHistory(HistoryTabTest.tab(rows));
		r.onHistoryTab();
		tickAfter(0);
	}

	private void offer(int slot, GrandExchangeOfferState state, int quantity, long spent)
	{
		r.onOffer(slot, slot(state, quantity, spent));
	}

	private static GrandExchangeOffer slot(GrandExchangeOfferState state, int quantity, long spent)
	{
		return new GrandExchangeOffer()
		{
			@Override public int getQuantitySold() { return quantity; }
			@Override public int getItemId() { return SHARK; }
			@Override public int getTotalQuantity() { return 10_000; }
			@Override public long getPrice() { return 800; }
			@Override public long getSpent() { return spent; }
			@Override public GrandExchangeOfferState getState() { return state; }
		};
	}

	private void tickAfter(int seconds)
	{
		now = now.plusSeconds(seconds);
		r.onTick();
	}

	private Consumer<OffersOutcome> last()
	{
		return answers.get(answers.size() - 1);
	}

	private void answer(Kind kind)
	{
		last().accept(OffersOutcome.of(kind));
	}

	private JsonObject json(int request)
	{
		return new JsonParser().parse(sent.get(request)).getAsJsonObject();
	}

	private JsonArray array(int request)
	{
		return json(request).getAsJsonArray("offers");
	}

	/** "seq:state:quantity" for each report of a request. */
	private String offers(int request)
	{
		final List<String> out = new ArrayList<>();
		array(request).forEach(e ->
		{
			final JsonObject o = e.getAsJsonObject();
			out.add(o.get("seq").getAsString() + ":" + o.get("state").getAsString()
				+ (o.has("quantity") ? ":" + o.get("quantity").getAsString() : ""));
			assertFalse(o.get("slot").isJsonNull());
		});
		return String.join(" ", out);
	}
}
