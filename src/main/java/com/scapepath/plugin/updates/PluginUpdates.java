/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.updates;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nullable;
import lombok.Value;

/** The player's duel, competitions, flips and news, as {@code POST /api/runelite/updates} describes them. */
@Value
public class PluginUpdates
{
	public static final PluginUpdates EMPTY = new PluginUpdates(
		null, null, Collections.emptyList(), null, Collections.emptyList(), null, 300);

	/** This week's duel, or null without one. */
	@Nullable Duel duel;
	/** Last week's duel, once settled. */
	@Nullable Duel lastDuel;
	List<Competition> competitions;
	/** The chat line to use when several things are new at once. */
	@Nullable String summary;
	List<News> news;
	/** Null when flips aren't tracked for this character. */
	@Nullable Flips flips;
	long refreshAfterSeconds;

	@Value
	public static class Duel
	{
		/** "XP" or, for a boss, "Vorkath kills". */
		String measure;
		@Nullable Instant endsAt;
		String yourName;
		long yourScore;
		String rivalName;
		long rivalScore;
		@Nullable Long rivalCombatLevel;
		/** Journey XP paid, once settled. */
		@Nullable Long reward;

		/** Positive when the player is ahead. */
		public long getLead()
		{
			return yourScore - rivalScore;
		}
	}

	public enum Phase { UPCOMING, LIVE, FINISHED }

	@Value
	public static class Competition
	{
		String id;
		String title;
		Phase phase;
		/** "XP" or "kills". */
		String measure;
		/** The skill being raced, or null for a boss. */
		@Nullable String skill;
		@Nullable Instant startsAt;
		@Nullable Instant endsAt;
		@Nullable String prize;
		@Nullable Long firstReward;
		/** Null when this character isn't entered. */
		@Nullable Entry you;
		/** The player's other character that is entered instead. */
		@Nullable String enteredAs;
		/** Journey XP won, once finished. */
		@Nullable Long earned;
	}

	@Value
	public static class Entry
	{
		long gained;
		/** XP in the skill when the count started; null before that, and for bosses. */
		@Nullable Long baseline;
		long place;
		long entrants;
		/** Null in first place. */
		@Nullable Long toNextPlace;
		@Nullable String clan;
	}

	@Value
	public static class Flips
	{
		/** Bought and not sold yet, one line an item. */
		List<Holding> holding;
		/** Grand Exchange slots in use. */
		List<Offer> offers;
		/** Buys that finished and offers to look at, each said once in chat. */
		List<News> news;
	}

	@Value
	public static class Holding
	{
		int itemId;
		String name;
		long quantity;
		/** The average paid for one, as text because it can have decimals. */
		String paid;
		/** Null when the item hasn't traded lately. */
		@Nullable Long sellAt;
		@Nullable Long breakEven;
		/** For all of them at {@code sellAt}, after tax. */
		@Nullable Long profit;
	}

	@Value
	public static class Offer
	{
		public enum Tone { GOOD, BAD, PLAIN }

		int itemId;
		String name;
		boolean buy;
		long price;
		long total;
		long quantity;
		Tone tone;
		/** What to do about it. */
		@Nullable String note;
	}

	@Value
	public static class News
	{
		/** Never changes for the same happening, so it can be announced exactly once. */
		String id;
		String text;
	}
}
