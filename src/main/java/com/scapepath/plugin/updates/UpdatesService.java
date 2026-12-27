/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.updates;

import com.scapepath.plugin.transport.ScapePathTransport.UpdatesOutcome;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import javax.inject.Inject;
import javax.inject.Singleton;

/**
 * Keeps the player's standings current while they are logged in.
 *
 * <p>Driven by the game tick, so nothing is asked at the login screen. It never touches the
 * network itself: requests go to the {@link Source}, which is the gated
 * {@code ConnectionManager}. Standings belong to one character and are dropped the moment a
 * different one logs in.</p>
 */
@Singleton
public class UpdatesService
{
	/** Asks ScapePath, answering later. False means no request may be made right now. */
	public interface Source
	{
		boolean fetch(long accountHash, Consumer<UpdatesOutcome> onResult);
	}

	static final Duration MIN_REFRESH = Duration.ofMinutes(1);
	static final Duration RETRY = Duration.ofMinutes(5);
	/** A sync may ask for fresh standings early, but not more often than this. */
	static final Duration AFTER_SYNC_GAP = Duration.ofSeconds(30);

	/** Chat is for playing: at most one line in this time. What is new meanwhile makes one line together. */
	static final Duration CHAT_GAP = Duration.ofMinutes(15);

	private final NewsAnnouncer announcer;
	private final Supplier<Instant> clock;

	private Source source = (hash, onResult) -> false;
	private Consumer<UpdatesView> listener = view -> { };
	private Consumer<String> chat = message -> { };

	private UpdatesView view = UpdatesView.of(UpdatesView.Status.WAITING_FOR_LOGIN);
	private long accountHash = -1L;
	private Instant nextAt = Instant.EPOCH;
	private Instant lastAskedAt = Instant.EPOCH;
	private Instant nextChatAt = Instant.EPOCH;
	private boolean inFlight;
	private boolean connected;
	private boolean failing;
	@Nullable private Instant lastSyncAt;
	/** Goes up whenever the character or link changes, so a late answer is ignored. */
	private int generation;
	@Nullable private PluginUpdates toAnnounce;
	/** Something was saved while a question was out, so its answer may already be old. */
	private boolean askAgain;

	@Inject
	public UpdatesService(NewsAnnouncer announcer)
	{
		this(announcer, Instant::now);
	}

	/** Test seam. */
	UpdatesService(NewsAnnouncer announcer, Supplier<Instant> clock)
	{
		this.announcer = announcer;
		this.clock = clock;
	}

	public synchronized void start(Source source, Consumer<UpdatesView> listener, Consumer<String> chat)
	{
		this.source = source;
		this.listener = listener;
		this.chat = chat;
	}

	public synchronized void stop()
	{
		source = (hash, onResult) -> false;
		listener = v -> { };
		chat = message -> { };
		accountHash = -1L;
		connected = false;
		lastSyncAt = null;
		forget(UpdatesView.Status.WAITING_FOR_LOGIN);
	}

	/** Call once per game tick while logged in. */
	public synchronized void onTick(long hash)
	{
		if (hash == -1L)
		{
			return;
		}
		if (hash != accountHash)
		{
			accountHash = hash;
			forget(UpdatesView.Status.LOADING);
		}
		if (!connected)
		{
			return;
		}
		final Instant now = clock.get();
		// Here rather than when the answer lands, so the player is certainly in game.
		if (toAnnounce != null && !now.isBefore(nextChatAt))
		{
			String message = announcer.next(toAnnounce);
			if (message == null)
			{
				message = announcer.nextFlip(toAnnounce);
			}
			if (message == null)
			{
				toAnnounce = null;
			}
			else
			{
				// Kept, because there may be a line about flips for next time.
				nextChatAt = now.plus(CHAT_GAP);
				chat.accept(message);
			}
		}

		if (inFlight || now.isBefore(nextAt))
		{
			return;
		}
		final int asked = generation;
		askAgain = false;
		inFlight = true;
		if (source.fetch(hash, outcome -> onResult(asked, outcome)))
		{
			lastAskedAt = now;
			if (view.getStatus() == UpdatesView.Status.SYNC_OFF)
			{
				show(UpdatesView.of(UpdatesView.Status.LOADING));
			}
		}
		else
		{
			inFlight = false;
			if (view.getStatus() != UpdatesView.Status.SYNC_OFF)
			{
				show(UpdatesView.of(UpdatesView.Status.SYNC_OFF));
			}
		}
	}

	/** Call whenever the connection changes state. */
	public synchronized void onConnection(boolean nowConnected, @Nullable Instant syncedAt)
	{
		if (nowConnected != connected)
		{
			connected = nowConnected;
			lastSyncAt = syncedAt;
			forget(accountHash == -1L ? UpdatesView.Status.WAITING_FOR_LOGIN : UpdatesView.Status.LOADING);
			return;
		}
		if (syncedAt != null && !syncedAt.equals(lastSyncAt))
		{
			lastSyncAt = syncedAt;
			if (Duration.between(lastAskedAt, clock.get()).compareTo(AFTER_SYNC_GAP) >= 0)
			{
				nextAt = Instant.EPOCH;
			}
		}
	}

	/** Call when ScapePath saved a Grand Exchange offer: its sell price should show up soon. */
	public synchronized void onOffersSaved()
	{
		askAgain = inFlight;
		final Instant soon = lastAskedAt.plus(AFTER_SYNC_GAP);
		// Never sooner than ScapePath asked for after it couldn't answer.
		if (view.getStatus() == UpdatesView.Status.READY && !failing && soon.isBefore(nextAt))
		{
			nextAt = soon;
		}
	}

	private synchronized void onResult(int asked, UpdatesOutcome outcome)
	{
		if (asked != generation)
		{
			return;
		}
		inFlight = false;
		failing = outcome.getKind() != UpdatesOutcome.Kind.SUCCESS;
		final Instant now = clock.get();
		switch (outcome.getKind())
		{
			case SUCCESS:
				final PluginUpdates updates = outcome.getUpdates();
				nextAt = now.plus(longest(MIN_REFRESH, Duration.ofSeconds(updates.getRefreshAfterSeconds())));
				if (askAgain)
				{
					nextAt = lastAskedAt.plus(AFTER_SYNC_GAP);
				}
				toAnnounce = updates;
				show(new UpdatesView(UpdatesView.Status.READY, updates));
				break;
			case NOT_LINKED:
				nextAt = now.plus(RETRY);
				show(UpdatesView.of(UpdatesView.Status.NOT_LINKED));
				break;
			case UNAVAILABLE:
			default:
				nextAt = now.plus(longest(RETRY, Duration.ofSeconds(outcome.getRetryAfterSeconds())));
				// A blip shouldn't wipe standings that were right a few minutes ago.
				if (view.getStatus() != UpdatesView.Status.READY)
				{
					show(UpdatesView.of(UpdatesView.Status.UNAVAILABLE));
				}
				break;
		}
	}

	private void forget(UpdatesView.Status status)
	{
		generation++;
		inFlight = false;
		toAnnounce = null;
		askAgain = false;
		failing = false;
		nextAt = Instant.EPOCH;
		show(UpdatesView.of(status));
	}

	private void show(UpdatesView next)
	{
		view = next;
		listener.accept(next);
	}

	private static Duration longest(Duration a, Duration b)
	{
		return a.compareTo(b) >= 0 ? a : b;
	}
}
