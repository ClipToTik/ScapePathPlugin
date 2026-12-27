/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.flips;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.runelite.api.widgets.Widget;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import org.junit.Test;

/** The texts are built exactly as the game's script 1645 builds them. */
public class HistoryTabTest
{
	static final int HYDRA_LEATHER = 22983;
	private static final int NOTED = 22984;

	/* ------------------------------ the price text ------------------------------ */

	@Test
	public void oneItem()
	{
		assertEquals(7_601_515, gp(price(7_601_515, 0, 1), 1, false));
		assertEquals(1, gp("<col=ffb83f>1\u00a0coin</col>", 1, false));
	}

	@Test
	public void severalItems()
	{
		assertEquals(53_210_605, gp(price(53_210_605, 0, 7), 7, false));
		assertEquals("each is rounded down", 1_000, gp(price(1_000, 0, 3), 3, false));
		assertEquals("more than an int holds", 5_000_000_000L, gp(price(5_000_000_000L, 0, 2), 2, false));
	}

	@Test
	public void aTaxedSaleIsTheTotalBeforeTax()
	{
		assertEquals(51_100_000, gp(price(51_100_000, 1_022_000, 7), 7, true));
		assertEquals(7_300_000, gp(price(7_300_000, 146_000, 1), 1, true));
		assertEquals(3, gp("<long_price=3><long_tax=2><col=ffb83f>1\u00a0coin</col><br><col=9f9f9f>"
			+ "(<long_price:spacer> -\u00a0<long_tax:spacer>)</col>", 1, true));
	}

	@Test
	public void anUntaxedSale()
	{
		assertEquals(4_900, gp(price(4_900, 0, 100), 100, true));
		assertEquals(49, gp(price(49, 0, 1), 1, true));
	}

	@Test
	public void numbersAlreadyWrittenOut()
	{
		assertEquals(53_210_605, gp("<col=ffb83f>53,210,605\u00a0coins</col><br>=\u00a07,601,515\u00a0each", 7, false));
		assertEquals(51_100_000, gp("<col=ffb83f>50,078,000\u00a0coins</col><br><col=9f9f9f>"
			+ "(51,100,000 -\u00a01,022,000)</col><br>=\u00a07,154,000\u00a0each", 7, true));
	}

	@Test
	public void unreadable()
	{
		for (String text : new String[]{null, "", "coins", "Lots of coins", "-5 coins", "5 coins 6 coins", "1,23 coins",
			"<long_price=700><col=ffb83f><long_other:spacer>\u00a0coins</col>", "0 coins",
			"9,999,999,999,999,999 coins", "99,999,999,999,999,999,999 coins"})
		{
			assertEquals(text, true, gp(text, 1, false) < 1);
		}
	}

	@Test
	public void numbersThatDisagreeAreUnreadable()
	{
		assertEquals("before less tax isn't the total", -1, gp("90 coins<br>(100 - 5)", 1, true));
		assertEquals("a buy is never taxed", -1, gp("95 coins<br>(100 - 5)", 1, false));
		assertEquals("another amount", -1, gp(price(53_210_605, 0, 7), 8, false));
		assertEquals("several, but no price each", -1, gp(price(700, 0, 1), 7, false));
		assertEquals("one, with a price each", -1, gp("700 coins<br>= 700 each", 1, false));
		assertEquals(-1, gp(price(700, 0, 1), 0, false));
	}

	/* ------------------------------ the whole tab ------------------------------ */

	@Test
	public void readsEveryTradeInOrderAsNormalItems()
	{
		final List<Trade> trades = read(tab(
			row("Sold:", NOTED, 7, price(51_100_000, 1_022_000, 7)),
			row("Bought:", HYDRA_LEATHER, 7, price(53_210_605, 0, 7))));
		assertEquals(Arrays.asList(new Trade(true, HYDRA_LEATHER, 7, 51_100_000),
			new Trade(false, HYDRA_LEATHER, 7, 53_210_605)), trades);
	}

	@Test
	public void oneBadRowMeansNoList()
	{
		final Widget[] good = row("Bought:", HYDRA_LEATHER, 7, price(53_210_605, 0, 7));
		assertNull(read(tab(good, row("Bought:", HYDRA_LEATHER, 7, "?"))));
		assertNull(read(tab(good, row("Swapped:", HYDRA_LEATHER, 7, price(700, 0, 7)))));
		assertNull(read(tab(good, row("Sold:", -1, 7, price(700, 0, 7)))));
		assertNull(read(tab(good, new Widget[6])));
	}

	@Test
	public void anEmptyOrHalfFilledTabIsNoList()
	{
		assertNull(read());
		assertNull(read(widget("You have no recorded Grand Exchange trades.", -1, 0)));
		assertNull(read(Arrays.copyOf(row("Bought:", HYDRA_LEATHER, 1, price(700, 0, 1)), 5)));
	}

	/* ------------------------------ helpers ------------------------------ */

	private static long gp(String text, int quantity, boolean sale)
	{
		return HistoryTab.totalBeforeTax(text, quantity, sale);
	}

	private static List<Trade> read(Widget... widgets)
	{
		return HistoryTab.read(widgets, id -> id == NOTED ? HYDRA_LEATHER : id);
	}

	static String price(long total, long tax, int quantity)
	{
		final long net = total - tax;
		final String text = tax == 0
			? "<long_price=" + total + "><col=ffb83f><long_price:spacer>\u00a0coins</col>"
			: "<long_net=" + net + "><long_price=" + total + "><long_tax=" + tax + "><col=ffb83f><long_net:spacer>"
				+ "\u00a0coins</col><br><col=9f9f9f>(<long_price:spacer> -\u00a0<long_tax:spacer>)</col>";
		return quantity == 1 ? text
			: "<long_0=" + net / quantity + ">" + text + "<br>=\u00a0<long_0:spacer>\u00a0each";
	}

	static Widget[] row(String side, int itemId, int quantity, String price)
	{
		return new Widget[]{widget("", -1, 0), widget("", -1, 0), widget(side, -1, 0), widget("Hydra leather", -1, 0),
			widget("", itemId, quantity), widget(price, -1, 0)};
	}

	static Widget[] tab(Widget[]... rows)
	{
		final List<Widget> all = new ArrayList<>();
		for (Widget[] row : rows)
		{
			all.addAll(Arrays.asList(row));
		}
		return all.toArray(new Widget[0]);
	}

	private static Widget widget(String text, int itemId, int quantity)
	{
		return (Widget) Proxy.newProxyInstance(Widget.class.getClassLoader(), new Class<?>[]{Widget.class},
			(proxy, method, args) ->
			{
				switch (method.getName())
				{
					case "getText":
						return text;
					case "getItemId":
						return itemId;
					case "getItemQuantity":
						return quantity;
					default:
						throw new UnsupportedOperationException(method.getName());
				}
			});
	}
}
