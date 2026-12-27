/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.ui;

import com.scapepath.plugin.ScapePath;
import com.scapepath.plugin.updates.PluginUpdates.Flips;
import com.scapepath.plugin.updates.PluginUpdates.Holding;
import com.scapepath.plugin.updates.PluginUpdates.Offer;
import java.awt.Color;
import java.awt.Dimension;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;

/** What the player bought and what to sell it for, then their open offers. EDT only. */
class FlipsView extends JPanel
{
	private static final String PATH = "/flipping?view=flips";
	private static final int MAX_HOLDING = 6;

	/** Puts an item's picture on a label once it has loaded. */
	private BiConsumer<Integer, JLabel> itemIcons = (id, label) -> { };
	private Consumer<String> browser = url -> { };

	@Nullable private Flips shown;

	FlipsView()
	{
		setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
		setOpaque(false);
		setAlignmentX(LEFT_ALIGNMENT);
		setVisible(false);
	}

	void setHelpers(BiConsumer<Integer, JLabel> itemIcons, Consumer<String> browser)
	{
		this.itemIcons = itemIcons;
		this.browser = browser;
	}

	/** Null hides it: flips aren't tracked for this character. */
	void setFlips(@Nullable Flips flips)
	{
		if (Objects.equals(flips, shown))
		{
			return;
		}
		shown = flips;
		removeAll();
		setVisible(flips != null);
		if (flips != null)
		{
			add(Ui.section("Your flips"));
			if (flips.getHolding().isEmpty() && flips.getOffers().isEmpty())
			{
				final JPanel card = Ui.card(this::open);
				card.add(Ui.wrapped("Buy something on the Grand Exchange. The price to sell it at shows up here.", Ui.MUTED, Ui.TEXT));
				add(card);
			}
			for (int i = 0; i < Math.min(MAX_HOLDING, flips.getHolding().size()); i++)
			{
				add(holding(flips.getHolding().get(i)));
				add(Ui.gap(5));
			}
			final int more = flips.getHolding().size() - MAX_HOLDING;
			if (more > 0)
			{
				add(Ui.line("And " + more + " more on the website", Ui.MUTED));
				add(Ui.gap(5));
			}
			for (Offer o : flips.getOffers())
			{
				add(offer(o));
				add(Ui.gap(5));
			}
		}
		revalidate();
		repaint();
	}

	private void open()
	{
		browser.accept(ScapePath.API_BASE_URL + PATH);
	}

	private JPanel holding(Holding h)
	{
		final JPanel card = Ui.card(this::open);
		card.add(heading(h.getItemId(), h.getName(), "Paid " + h.getPaid() + " x " + Ui.number(h.getQuantity())));
		card.add(Ui.gap(6));
		if (h.getSellAt() == null)
		{
			card.add(Ui.wrapped("No trades in the last day, so no price to go by yet.", Ui.MUTED, Ui.TEXT));
			return card;
		}
		final long profit = h.getProfit() == null ? 0 : h.getProfit();
		// Gold is the price to list at. When it's losing, that is the one that gets the gp back.
		card.add(profit < 0 ? Ui.ends(Ui.line("Sells for", Ui.MUTED), Ui.line(Ui.number(h.getSellAt()), Color.WHITE))
			: Ui.ends(Ui.line("Sell at", Color.WHITE), Ui.bold(Ui.number(h.getSellAt()), Ui.GOLD)));
		card.add(Ui.ends(Ui.line(profit < 0 ? "Loss if sold now" : "Profit after tax", Ui.MUTED),
			Ui.line((profit > 0 ? "+" : "") + Ui.number(profit), profit < 0 ? Ui.BAD : Ui.GOOD)));
		if (profit < 0 && h.getBreakEven() != null)
		{
			card.add(Ui.ends(Ui.line("Break even at", Color.WHITE), Ui.bold(Ui.number(h.getBreakEven()), Ui.GOLD)));
		}
		return card;
	}

	private JPanel offer(Offer o)
	{
		final boolean bad = o.getTone() == Offer.Tone.BAD;
		final JPanel card = bad ? Ui.card(Ui.BAD, this::open) : Ui.card(this::open);
		card.add(heading(o.getItemId(), o.getName(), (o.isBuy() ? "Buying" : "Selling") + " at " + Ui.number(o.getPrice())));
		card.add(Ui.gap(6));
		card.add(new Ui.Bar(o.getTotal() == 0 ? 0 : o.getQuantity() / (double) o.getTotal(), Ui.GOLD));
		card.add(Ui.gap(3));
		card.add(Ui.line(Ui.number(o.getQuantity()) + " of " + Ui.number(o.getTotal()), Ui.MUTED));
		if (o.getNote() != null)
		{
			card.add(Ui.wrapped(o.getNote(), bad ? Ui.BAD : o.getTone() == Offer.Tone.GOOD ? Ui.GOOD : Ui.MUTED, Ui.TEXT));
		}
		return card;
	}

	private JPanel heading(int itemId, String name, String under)
	{
		final JLabel icon = new JLabel();
		icon.setPreferredSize(new Dimension(32, 32));
		icon.setHorizontalAlignment(JLabel.CENTER);
		itemIcons.accept(itemId, icon);
		final JPanel text = Ui.column();
		text.add(Ui.bold(name, Color.WHITE));
		text.add(Ui.line(under, Ui.MUTED));
		return Ui.beside(text, Ui.tile(icon));
	}
}
