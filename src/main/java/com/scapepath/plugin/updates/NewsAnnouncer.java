/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.updates;

import com.scapepath.plugin.ScapePath;
import com.scapepath.plugin.ScapePathConfig;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.client.config.ConfigManager;

/**
 * Turns news into at most one chat line for events and one for flips, and remembers what has been said so that nothing
 * is ever announced twice, including after a restart.
 */
@Singleton
public class NewsAnnouncer
{
	/** Not a {@code @ConfigItem}, so it never shows in settings. */
	static final String KEY_SEEN = "seenNews";
	/**
	 * Far more than can be current at once, so only long-finished news is forgotten. Anything
	 * forgotten while it is still current would be said again and again.
	 */
	static final int MAX_REMEMBERED = 500;

	private final BooleanSupplier enabled;
	private final Supplier<String> load;
	private final Consumer<String> save;

	@Inject
	public NewsAnnouncer(ScapePathConfig config, ConfigManager configManager)
	{
		this(config::eventMessages,
			() -> configManager.getConfiguration(ScapePath.CONFIG_GROUP, KEY_SEEN),
			seen -> configManager.setConfiguration(ScapePath.CONFIG_GROUP, KEY_SEEN, seen));
	}

	/** Test seam. */
	NewsAnnouncer(BooleanSupplier enabled, Supplier<String> load, Consumer<String> save)
	{
		this.enabled = enabled;
		this.load = load;
		this.save = save;
	}

	/** The one line to show now, or null when there is nothing new. Marks it all as said. */
	@Nullable
	public String next(PluginUpdates updates)
	{
		return next(updates.getNews(), updates.getSummary() != null ? updates.getSummary()
			: "You have several new ScapePath results. Open the ScapePath panel to see them.");
	}

	/** The same for flips, which are never folded into the line about duels and competitions. */
	@Nullable
	public String nextFlip(PluginUpdates updates)
	{
		return updates.getFlips() == null ? null : next(updates.getFlips().getNews(),
			"Several of your Grand Exchange offers have news. Open the ScapePath panel to see what to sell for.");
	}

	@Nullable
	private String next(List<PluginUpdates.News> news, String several)
	{
		if (!enabled.getAsBoolean())
		{
			return null;
		}
		final String stored = load.get();
		final Set<String> seen = new LinkedHashSet<>();
		if (stored != null && !stored.isEmpty())
		{
			seen.addAll(Arrays.asList(stored.split(",")));
		}

		final List<PluginUpdates.News> fresh = new ArrayList<>();
		for (PluginUpdates.News n : news)
		{
			final String id = n.getId().replace(',', '_');
			// Current news moves to the end, so trimming only ever drops old news.
			if (!seen.remove(id))
			{
				fresh.add(n);
			}
			seen.add(id);
		}
		if (fresh.isEmpty())
		{
			return null;
		}

		final List<String> ids = new ArrayList<>(seen);
		save.accept(String.join(",", ids.subList(Math.max(0, ids.size() - MAX_REMEMBERED), ids.size())));

		return fresh.size() == 1 ? fresh.get(0).getText() : several;
	}
}
