/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;

/**
 * ScapePath configuration surface.
 *
 * <p>Connecting and disconnecting are driven from the plugin's side panel (you enter a
 * one-time code generated on the ScapePath website), so there is no "connect" toggle
 * here. This config exposes only a read-only status line and the automatic-sync
 * preference. The device token is stored under a hidden key and is never shown here.</p>
 */
@ConfigGroup(ScapePath.CONFIG_GROUP)
public interface ScapePathConfig extends Config
{
	// New, entirely separate config key. The historical "syncEnabled" key is
	// deliberately NOT reused so existing users do not inherit their previous
	// (default-on) value; this new key defaults to false and requires explicit opt-in.
	String KEY_SYNC_ENABLED = "scapePathDataSyncEnabled";
	String KEY_POST_DROPS = "scapePathPostDrops";
	String KEY_TRACK_FLIPS = "scapePathTrackFlips";
	String KEY_EVENT_MESSAGES = "scapePathEventMessages";

	@ConfigSection(
		name = "Connection",
		description = "Connect this RuneLite client to your ScapePath account (use the side panel)",
		position = 0
	)
	String connectionSection = "connection";

	@ConfigSection(
		name = "Account Sync",
		description = "Control whether account progression is synchronized with ScapePath",
		position = 1
	)
	String accountSyncSection = "accountSync";

	@ConfigItem(
		keyName = "connectionStatus",
		name = "Status",
		description = "Current ScapePath connection status (read-only). Connect from the side panel.",
		section = connectionSection,
		position = 0
	)
	default String connectionStatus()
	{
		// Placeholder. The live status is surfaced by the plugin via ConfigManager.
		return "Not connected";
	}

	@ConfigItem(
		keyName = KEY_SYNC_ENABLED,
		name = "Enable account data sync",
		description = "Master switch for all ScapePath networking. When OFF, this plugin makes "
			+ "no outbound network requests of any kind — connecting, syncing and disconnecting "
			+ "are all disabled. When ON and connected, it syncs your ScapePath account data to "
			+ "the ScapePath website. Nothing but your own account state is ever sent; no "
			+ "passwords, cookies or Jagex credentials.",
		warning = "This plugin submits your IP address, and may submit various account data, to a 3rd-party server not controlled or verified by Runelite developers.",
		section = accountSyncSection,
		position = 0
	)
	default boolean syncEnabled()
	{
		return false;
	}

	@ConfigItem(
		keyName = KEY_POST_DROPS,
		name = "Post big drops",
		description = "Post your drops worth 500K or more, new pets and new collection log uniques to your "
			+ "ScapePath feed, where other players can see them. Sends the item ids and amounts, where "
			+ "they came from and your kill count. Needs account data sync on and a connected account. "
			+ "Who can see them, and the minimum value, are set on the ScapePath website.",
		warning = "This posts your drops on the ScapePath website, where other players can see them.",
		section = accountSyncSection,
		position = 1
	)
	default boolean postDrops()
	{
		return false;
	}

	@ConfigItem(
		keyName = KEY_TRACK_FLIPS,
		name = "Track my flips",
		description = "Fill in My flips on ScapePath from your own Grand Exchange offers, and show what to sell for. Sends the "
			+ "item, price, amounts and slot of each of your offers, and whether it is filling, finished, "
			+ "cancelled or collected. When you open the Grand Exchange history tab, also sends the trades it "
			+ "lists: bought or sold, the item, amount and total gp. Needs ScapePath Pro, account data sync on and a connected account.",
		warning = "This plugin submits your IP address, your Grand Exchange offers and your Grand Exchange trade history to a 3rd-party server not controlled or verified by Runelite developers.",
		section = accountSyncSection,
		position = 2
	)
	default boolean trackFlips()
	{
		return false;
	}

	@ConfigItem(
		keyName = KEY_EVENT_MESSAGES,
		name = "Chat messages",
		description = "Show one chat message, only to you, when there is something new in your ScapePath duel "
			+ "or competitions, or a tracked flip is ready to sell. Each thing is mentioned once, with at least 15 minutes between messages. Needs account data sync on and a connected account.",
		section = accountSyncSection,
		position = 3
	)
	default boolean eventMessages()
	{
		return true;
	}
}
