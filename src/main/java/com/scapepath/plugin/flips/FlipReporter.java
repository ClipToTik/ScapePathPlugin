/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.flips;

import com.scapepath.plugin.ScapePath;
import com.scapepath.plugin.ScapePathConfig;
import com.scapepath.plugin.game.GameStateAccessor;
import com.scapepath.plugin.transport.JsonWriter;
import com.scapepath.plugin.transport.ScapePathTransport.OffersOutcome;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.GrandExchangeOffer;
import net.runelite.api.GrandExchangeOfferState;
import net.runelite.api.widgets.Widget;

/**
 * Tells ScapePath how the player's own Grand Exchange offers stand, so the website can fill in
 * their flips, and which trades the history tab lists when they open it. Off until the player
 * turns on "Track my flips".
 *
 * <p>The website works out what changed from the order of the reports, so they go out in
 * order, one request at a time, and a request nobody answered is repeated exactly.</p>
 *
 * <p>Offers and ticks arrive on the client thread and answers on a network thread, so every
 * method is synchronized. None of them block. Holds no reference to the network: requests go
 * to the sender, which is the gated {@code ConnectionManager}.</p>
 */
@Slf4j
@Singleton
public class FlipReporter
{
	/** Hands a request to the network. False when nothing can be sent, and then no answer follows. */
	public interface Sender
	{
		boolean send(String json, Consumer<OffersOutcome> onResult);
	}

	/** The website takes this many reports in one request. */
	static final int MAX_BATCH = 64;
	/** Far more than hours without a connection would leave behind. */
	static final int MAX_WAITING = 500;
	/** How soon to send once an offer finishes, is cancelled or is collected. */
	static final Duration SOON = Duration.ofSeconds(5);
	/** How often to send while an offer is only filling. */
	static final Duration FILLING_GAP = Duration.ofSeconds(30);
	static final Duration FIRST_RETRY = Duration.ofSeconds(30);
	static final Duration LAST_RETRY = Duration.ofMinutes(5);
	static final Duration PRO_RETRY = Duration.ofHours(1);

	private final GameStateAccessor game;
	private final BooleanSupplier enabled;
	private final Supplier<Instant> clock;

	private Sender sender = (json, onResult) -> false;
	private Sender historySender = (json, onResult) -> false;
	private Runnable syncFirst = () -> { };
	private Consumer<Boolean> proListener = needed -> { };
	private Runnable onSaved = () -> { };

	private String session = UUID.randomUUID().toString();
	private long seq;
	/**
	 * The slots have to be read once, because the client only reports them on login, on a hop or
	 * when they change, and the website may not have what it said then.
	 */
	private boolean slotsUnread = true;

	/** Reports that arrived before the game said whose they are. */
	private final List<OfferReport> unclaimed = new ArrayList<>();
	/** The account that everything in {@link #waiting} and {@link #batch} belongs to. */
	private long owner = -1L;
	private final List<OfferReport> waiting = new ArrayList<>();
	/** The request being sent, or to be sent again, exactly as it first went out. */
	@Nullable private String batch;
	/** A request is out. Outlives {@link #clear()}, so a second one never overlaps it. */
	private boolean sending;

	private Instant due = Instant.MAX;
	private Instant lastSentAt = Instant.EPOCH;
	private Instant retryAt = Instant.EPOCH;
	private int failures;

	/** The history tab as it was last read, until the website has answered. */
	@Nullable private String history;
	/** The last one the website answered for good. It isn't sent again. */
	@Nullable private String answeredHistory;
	private Instant historyRetryAt = Instant.EPOCH;
	private int historyFailures;

	private boolean proNeeded;
	private boolean proShown;

	@Inject
	public FlipReporter(GameStateAccessor game, ScapePathConfig config)
	{
		this(game, () -> config.syncEnabled() && config.trackFlips(), Instant::now);
	}

	/** Test seam. */
	FlipReporter(GameStateAccessor game, BooleanSupplier enabled, Supplier<Instant> clock)
	{
		this.game = game;
		this.enabled = enabled;
		this.clock = clock;
	}

	/**
	 * @param sender takes the state of the offers, {@code historySender} the history tab
	 * @param syncFirst asks for an account sync, for a character the website doesn't know yet
	 * @param proListener told when the website starts or stops saying this needs Pro
	 */
	public synchronized void start(Sender sender, Sender historySender, Runnable syncFirst,
		Consumer<Boolean> proListener, Runnable onSaved)
	{
		reset();
		this.sender = sender;
		this.historySender = historySender;
		this.syncFirst = syncFirst;
		this.proListener = proListener;
		this.onSaved = onSaved;
		session = UUID.randomUUID().toString();
		seq = 0;
	}

	public synchronized void stop()
	{
		reset();
		sender = (json, onResult) -> false;
		historySender = (json, onResult) -> false;
		syncFirst = () -> { };
		proListener = needed -> { };
	}

	/** Forget everything, including what the website said about Pro. For a disconnect. */
	public synchronized void reset()
	{
		clear();
		slotsUnread = true;
		answeredHistory = null;
		retryAt = Instant.EPOCH;
		historyRetryAt = Instant.EPOCH;
		proNeeded = false;
		showPro();
	}

	/** A slot changed. Client thread. */
	public synchronized void onOffer(int slot, GrandExchangeOffer offer)
	{
		final GrandExchangeOfferState state = offer.getState();
		// The client empties every slot while logging in and hopping. Those aren't collected offers.
		if (!enabled.getAsBoolean() || state == GrandExchangeOfferState.EMPTY && !game.isInGame())
		{
			return;
		}
		final OfferReport report = state == GrandExchangeOfferState.EMPTY
			? new OfferReport(slot, state, 0, 0, 0, 0, 0)
			: new OfferReport(slot, state, offer.getItemId(), offer.getPrice(), offer.getTotalQuantity(),
				offer.getQuantitySold(), offer.getSpent());
		if (report.isValid())
		{
			unclaimed.add(report);
			claim();
		}
	}

	/** The history tab was filled in. Client thread. */
	public synchronized void onHistoryTab()
	{
		if (!enabled.getAsBoolean() || !claim())
		{
			return;
		}
		final Widget[] widgets = game.getTradeHistoryWidgets();
		final List<Trade> trades = HistoryTab.read(widgets, game::canonicalItemId);
		if (trades == null)
		{
			if (widgets.length > 1) // one is the line that says there are no trades
			{
				log.debug("ScapePath: the Grand Exchange history tab could not be read");
			}
			return;
		}
		final JsonWriter w = new JsonWriter().beginObject()
			.name("schemaVersion").value((long) ScapePath.SCHEMA_VERSION)
			.name("accountHash").value(String.valueOf(owner))
			.name("trades").beginArray();
		trades.forEach(trade -> trade.write(w));
		final String json = w.endArray().endObject().toJson();
		history = json.equals(answeredHistory) ? null : json;
	}

	/** Client thread, once a game tick. */
	public synchronized void onTick()
	{
		if (!enabled.getAsBoolean())
		{
			clear();
			slotsUnread = true;
			showPro();
			return;
		}
		showPro();
		if (claim())
		{
			if (slotsUnread)
			{
				slotsUnread = false;
				readSlots();
				onHistoryTab(); // in case it was already open
			}
			send(false);
		}
	}

	private void readSlots()
	{
		final GrandExchangeOffer[] offers = game.getGrandExchangeOffers();
		for (int slot = 0; slot < offers.length; slot++)
		{
			if (offers[slot] != null)
			{
				onOffer(slot, offers[slot]);
			}
		}
	}

	/** Logging in: the client reports every slot itself, and until it has they only look empty. */
	public synchronized void onLogin()
	{
		slotsUnread = false;
	}

	/** The player is hopping: what the old world said and nobody claimed is void. */
	public synchronized void onHop()
	{
		slotsUnread = false;
		unclaimed.clear();
	}

	/** Back at the login screen: send what is waiting now, still as the account it belongs to. */
	public synchronized void onLogout()
	{
		unclaimed.clear();
		if (enabled.getAsBoolean())
		{
			send(true);
		}
	}

	/** Put new reports in the queue of the account that is logged in. False when there isn't one. */
	private boolean claim()
	{
		final long account = game.getAccountHash();
		if (!game.isLoggedIn() || account == -1L)
		{
			return false;
		}
		// Leagues, Deadman, beta and tournament worlds aren't the player's real account.
		if (game.isTemporaryWorld())
		{
			unclaimed.clear();
			return false;
		}
		if (account != owner)
		{
			final List<OfferReport> theirs = new ArrayList<>(unclaimed);
			clear();
			owner = account;
			unclaimed.addAll(theirs);
		}
		unclaimed.forEach(this::queue);
		unclaimed.clear();
		return true;
	}

	private void queue(OfferReport report)
	{
		for (int i = waiting.size() - 1; i >= 0; i--)
		{
			final OfferReport earlier = waiting.get(i);
			if (earlier.getSlot() == report.getSlot())
			{
				if (earlier.equals(report))
				{
					return;
				}
				if (report.replaces(earlier))
				{
					waiting.remove(i);
				}
				break;
			}
			// A sale closes the buys before it, so reports on one item never swap places.
			if (!report.isEmpty() && earlier.getItemId() == report.getItemId())
			{
				break;
			}
		}
		waiting.add(report);
		if (waiting.size() > MAX_WAITING)
		{
			waiting.remove(0);
		}

		final Instant soon = clock.get().plus(SOON);
		final Instant paced = lastSentAt.plus(FILLING_GAP);
		final Instant at = report.isFilling() && paced.isAfter(soon) ? paced : soon;
		if (at.isBefore(due))
		{
			due = at;
		}
	}

	/** One request at a time, offers first. */
	private void send(boolean now)
	{
		if (sending)
		{
			return;
		}
		if (offersDue(now))
		{
			lastSentAt = clock.get();
			send(sender, batch, this::onResult);
		}
		else if (history != null && !clock.get().isBefore(historyRetryAt))
		{
			send(historySender, history, this::onHistoryResult);
		}
	}

	private void send(Sender to, String json, BiConsumer<String, OffersOutcome> onResult)
	{
		sending = true;
		if (!to.send(json, outcome -> onResult.accept(json, outcome)))
		{
			sending = false;
			clear();
			// Nothing is linked yet. Once it is, the website still has to hear about these slots.
			slotsUnread = true;
		}
	}

	/** True when {@link #batch} should go out now. */
	private boolean offersDue(boolean now)
	{
		final Instant time = clock.get();
		if (time.isBefore(retryAt))
		{
			return false;
		}
		if (batch == null)
		{
			if (waiting.isEmpty() || !now && (time.isBefore(due) || time.isBefore(lastSentAt.plus(SOON))))
			{
				return false;
			}
			batch = nextBatch();
			due = waiting.isEmpty() ? Instant.MAX : time;
		}
		return true;
	}

	private String nextBatch()
	{
		final List<OfferReport> next = waiting.subList(0, Math.min(MAX_BATCH, waiting.size()));
		final JsonWriter w = new JsonWriter().beginObject()
			.name("schemaVersion").value((long) ScapePath.SCHEMA_VERSION)
			.name("accountHash").value(String.valueOf(owner))
			.name("session").value(session)
			.name("offers").beginArray();
		for (OfferReport report : next)
		{
			report.write(w, ++seq);
		}
		next.clear();
		return w.endArray().endObject().toJson();
	}

	private synchronized void onResult(String sent, OffersOutcome outcome)
	{
		sending = false;
		if (!sent.equals(batch))
		{
			return; // dropped while it was out: another account, or switched off
		}
		switch (outcome.getKind())
		{
			case SAVED:
				setProNeeded(false);
				answered();
				onSaved.run();
				break;
			case PRO_REQUIRED:
				answered();
				setProNeeded(true);
				break;
			case INVALID:
				answered();
				break;
			case UNAUTHORIZED:
				clear();
				break;
			case NOT_SYNCED:
				retryAt = nextTry(failures++, 0);
				syncFirst.run();
				break;
			case UNAVAILABLE:
			default:
				retryAt = nextTry(failures++, outcome.getRetryAfterSeconds());
				break;
		}
	}

	private synchronized void onHistoryResult(String sent, OffersOutcome outcome)
	{
		sending = false;
		if (!sent.equals(history))
		{
			return; // dropped while it was out, or the tab has changed since and that goes next
		}
		switch (outcome.getKind())
		{
			case SAVED:
				setProNeeded(false);
				historyAnswered();
				answeredHistory = sent;
				break;
			case PRO_REQUIRED:
				historyAnswered();
				setProNeeded(true);
				break;
			case INVALID:
				historyAnswered();
				answeredHistory = sent;
				break;
			case UNAUTHORIZED:
				clear();
				break;
			case NOT_SYNCED:
				historyRetryAt = nextTry(historyFailures++, 0);
				syncFirst.run();
				break;
			case UNAVAILABLE:
			default:
				historyRetryAt = nextTry(historyFailures++, outcome.getRetryAfterSeconds());
				break;
		}
	}

	private void answered()
	{
		batch = null;
		failures = 0;
	}

	private void historyAnswered()
	{
		history = null;
		historyFailures = 0;
	}

	/** What the website said about Pro counts for the offers and the history alike. */
	private void setProNeeded(boolean needed)
	{
		proNeeded = needed;
		if (needed)
		{
			retryAt = clock.get().plus(PRO_RETRY);
			historyRetryAt = retryAt;
		}
		showPro();
	}

	private Instant nextTry(int failed, long serverSeconds)
	{
		Duration wait = FIRST_RETRY.multipliedBy(1L << Math.min(failed, 4));
		if (wait.compareTo(LAST_RETRY) > 0)
		{
			wait = LAST_RETRY;
		}
		final Duration asked = Duration.ofSeconds(Math.min(serverSeconds, PRO_RETRY.getSeconds()));
		return clock.get().plus(asked.compareTo(wait) > 0 ? asked : wait);
	}

	/** Drop every report. A wait the website asked for still stands. */
	private void clear()
	{
		unclaimed.clear();
		waiting.clear();
		batch = null;
		owner = -1L;
		due = Instant.MAX;
		failures = 0;
		historyAnswered();
	}

	private void showPro()
	{
		final boolean show = proNeeded && enabled.getAsBoolean();
		if (show != proShown)
		{
			proShown = show;
			proListener.accept(show);
		}
	}
}
