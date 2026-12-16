/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.drops;

import com.scapepath.plugin.ScapePath;
import com.scapepath.plugin.ScapePathConfig;
import com.scapepath.plugin.game.GameStateAccessor;
import com.scapepath.plugin.transport.JsonWriter;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import javax.inject.Inject;
import javax.inject.Singleton;

/**
 * Decides which loot is worth telling ScapePath about, and describes it.
 *
 * <p>Off until the player turns on "Post big drops". Anything clearly under the website's
 * 500K floor is never sent. What IS sent is item ids and amounts; the website works out
 * names and values itself. In a PvP kill the other player's name is left out.</p>
 *
 * <p>Must be called on the client thread. Holds no reference to the network: finished
 * reports go to the sink, which is the gated {@code ConnectionManager}.</p>
 */
@Singleton
public class DropReporter
{
	/** Under the website's 500K, so a small price difference never loses a real drop. */
	static final long MIN_VALUE = 400_000;
	/** A kill count message belongs to loot that lands within this long of it. */
	static final Duration KILL_WINDOW = Duration.ofSeconds(30);

	private final GameStateAccessor game;
	private final BooleanSupplier enabled;
	private final Supplier<Instant> clock;
	private Consumer<String> sink = json -> { };

	@Nullable private DropMessages.KillCount lastKill;
	private Instant lastKillAt = Instant.EPOCH;

	@Inject
	public DropReporter(GameStateAccessor game, ScapePathConfig config)
	{
		this(game, config::postDrops, Instant::now);
	}

	/** Test seam. */
	DropReporter(GameStateAccessor game, BooleanSupplier enabled, Supplier<Instant> clock)
	{
		this.game = game;
		this.enabled = enabled;
		this.clock = clock;
	}

	public void setSink(@Nullable Consumer<String> sink)
	{
		this.sink = sink == null ? json -> { } : sink;
	}

	public void reset()
	{
		lastKill = null;
		lastKillAt = Instant.EPOCH;
	}

	/** @param items item id to amount, already merged into single stacks */
	public void onLoot(String source, boolean pvp, Map<Integer, Integer> items)
	{
		if (!ready() || items.isEmpty())
		{
			return;
		}
		long value = 0;
		for (Map.Entry<Integer, Integer> i : items.entrySet())
		{
			value += game.getItemPrice(i.getKey()) * i.getValue();
		}
		if (value < MIN_VALUE)
		{
			return;
		}

		final JsonWriter w = start("loot");
		if (pvp)
		{
			w.name("pvp").value(true);
		}
		else
		{
			w.name("source").value(source);
			final Integer kc = killsOf(source);
			if (kc != null)
			{
				w.name("killCount").value((long) kc);
			}
		}
		w.name("items").beginArray();
		for (Map.Entry<Integer, Integer> i : items.entrySet())
		{
			w.beginObject()
				.name("id").value((long) i.getKey())
				.name("quantity").value((long) i.getValue())
				.endObject();
		}
		w.endArray().endObject();
		sink.accept(w.toJson());
	}

	/** Game messages only, with any colour tags already removed. */
	public void onGameMessage(String message)
	{
		final DropMessages.KillCount kill = DropMessages.killCount(message);
		if (kill != null)
		{
			lastKill = kill;
			lastKillAt = clock.get();
			return;
		}
		final String logged = DropMessages.collectionItem(message);
		final boolean pet = logged == null && DropMessages.isNewPet(message);
		if ((logged == null && !pet) || !ready())
		{
			return;
		}
		final JsonWriter w = start(pet ? "pet" : "collection");
		w.name("itemName").value(pet ? "A new pet" : logged);
		if (recentKill())
		{
			w.name("source").value(lastKill.source).name("killCount").value((long) lastKill.count);
		}
		w.endObject();
		sink.accept(w.toJson());
	}

	private boolean ready()
	{
		// Leagues, Deadman, beta and tournament worlds aren't the player's real account.
		return enabled.getAsBoolean() && game.isLoggedIn() && game.getAccountHash() != -1L
			&& !game.isTemporaryWorld();
	}

	private JsonWriter start(String kind)
	{
		return new JsonWriter().beginObject()
			.name("schemaVersion").value((long) ScapePath.SCHEMA_VERSION)
			.name("accountHash").value(String.valueOf(game.getAccountHash()))
			.name("kind").value(kind);
	}

	private boolean recentKill()
	{
		return lastKill != null && Duration.between(lastKillAt, clock.get()).compareTo(KILL_WINDOW) <= 0;
	}

	@Nullable
	private Integer killsOf(String source)
	{
		return recentKill() && lastKill.source.equalsIgnoreCase(source) ? lastKill.count : null;
	}
}
