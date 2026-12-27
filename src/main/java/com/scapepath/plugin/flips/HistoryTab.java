/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.flips;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntUnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nullable;
import net.runelite.api.widgets.Widget;

/**
 * Reads the trades in the Grand Exchange history tab, newest first as the game lists them.
 * All or nothing: a list with one row that isn't fully understood is no list.
 *
 * <p>The game's script 1645 adds each trade as 6 widgets: background, icon, "Bought:" or
 * "Sold:", item name, item and price. The price is the total, then for a taxed sale
 * "(before - tax)", then for more than one item what each came to.</p>
 */
public final class HistoryTab
{
	/** The game's script that runs once, after every trade has been added. */
	public static final int FILLED_SCRIPT = 1646;

	private static final int WIDGETS_PER_TRADE = 6;
	private static final int SIDE = 2;
	private static final int ITEM = 4;
	private static final int PRICE = 5;
	/** The website takes this many. The game lists far fewer. */
	private static final int MAX_TRADES = 200;
	private static final long MAX_GP = 1_000_000_000_000_000L;

	/** The game keeps numbers apart from the text: {@code <long_net=700>} and then {@code <long_net:spacer>}. */
	private static final Pattern NUMBER = Pattern.compile("<((?:int|long)_\\w+)=(\\d{1,18})>");
	private static final Pattern NUMBER_USED = Pattern.compile("<((?:int|long)_\\w+):spacer>");
	private static final Pattern COLOUR = Pattern.compile("<col=\\w+>|</col>");
	private static final String N = "(\\d{1,3}(?:,\\d{3}){0,5}|\\d{1,18})";
	private static final Pattern PRICE_TEXT = Pattern.compile(
		N + " coins?(?:<br>\\(" + N + " - " + N + "\\))?(?:<br>= " + N + " each)?");

	private HistoryTab()
	{
	}

	/** Null when the tab is empty or any of it can't be read for certain. */
	@Nullable
	static List<Trade> read(Widget[] widgets, IntUnaryOperator canonicalItemId)
	{
		if (widgets.length == 0 || widgets.length % WIDGETS_PER_TRADE != 0)
		{
			return null;
		}
		final List<Trade> trades = new ArrayList<>();
		for (int i = 0; i < widgets.length && trades.size() < MAX_TRADES; i += WIDGETS_PER_TRADE)
		{
			final Widget side = widgets[i + SIDE];
			final Widget item = widgets[i + ITEM];
			final Widget price = widgets[i + PRICE];
			if (side == null || item == null || price == null || item.getItemId() <= 0)
			{
				return null;
			}
			final boolean sale = "Sold:".equals(side.getText());
			if (!sale && !"Bought:".equals(side.getText()))
			{
				return null;
			}
			final long gp = totalBeforeTax(price.getText(), item.getItemQuantity(), sale);
			if (gp < 1)
			{
				return null;
			}
			trades.add(new Trade(sale, canonicalItemId.applyAsInt(item.getItemId()), item.getItemQuantity(), gp));
		}
		return trades;
	}

	/** The gp for the whole trade before tax, or -1 unless every number in the text agrees. */
	static long totalBeforeTax(@Nullable String text, int quantity, boolean sale)
	{
		final Matcher m = PRICE_TEXT.matcher(text == null ? "" : plain(text));
		if (quantity < 1 || !m.matches())
		{
			return -1;
		}
		final long total = number(m.group(1));
		final boolean taxed = m.group(2) != null;
		final long before = taxed ? number(m.group(2)) : total;
		if (taxed && (!sale || before - number(m.group(3)) != total))
		{
			return -1;
		}
		final boolean several = m.group(4) != null;
		if (several != quantity > 1 || several && number(m.group(4)) != total / quantity)
		{
			return -1;
		}
		return before <= MAX_GP ? before : -1;
	}

	/** The text as the player sees it, with only the line breaks left as tags. */
	private static String plain(String text)
	{
		final Map<String, String> numbers = new HashMap<>();
		final Matcher given = NUMBER.matcher(text);
		while (given.find())
		{
			numbers.put(given.group(1), given.group(2));
		}
		final Matcher used = NUMBER_USED.matcher(given.replaceAll(""));
		final StringBuilder out = new StringBuilder();
		while (used.find())
		{
			// One that was never given stays a tag, and then the text doesn't match.
			used.appendReplacement(out, Matcher.quoteReplacement(numbers.getOrDefault(used.group(1), used.group())));
		}
		return COLOUR.matcher(used.appendTail(out)).replaceAll("").replace('\u00a0', ' ');
	}

	private static long number(String digits)
	{
		return Long.parseLong(digits.replace(",", ""));
	}
}
