/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.ui;

import com.scapepath.plugin.ScapePath;
import java.awt.Color;
import java.awt.Dimension;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JPanel;
import lombok.Value;

/**
 * The first things to do with ScapePath, ticked off as they happen. It goes away for good once
 * everything is done or the player hides it. EDT only.
 */
class GettingStartedView extends JPanel
{
	@Value
	private static class Step
	{
		String title;
		String how;
		boolean done;
		/** A page of the website, or null when it's done here in RuneLite. */
		@Nullable String path;
	}

	private Consumer<String> browser = url -> { };
	private Runnable onFinished = () -> { };
	private boolean finished;
	/** Only once connected. */
	private boolean shown;
	private boolean synced;
	private boolean entered;
	private boolean drops;
	private boolean flips;

	GettingStartedView()
	{
		setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
		setOpaque(false);
		setAlignmentX(LEFT_ALIGNMENT);
		rebuild();
	}

	void setBrowser(Consumer<String> browser)
	{
		this.browser = browser;
	}

	/** Told once, when there's nothing left to show it for. */
	void setFinished(boolean alreadyFinished, Runnable onFinished)
	{
		this.finished = alreadyFinished;
		this.onFinished = onFinished;
		rebuild();
	}

	void setShown(boolean shown)
	{
		this.shown = shown;
		setVisible(shown && !finished);
	}

	void setSynced(boolean synced)
	{
		if (synced != this.synced)
		{
			this.synced = synced;
			rebuild();
		}
	}

	void setEntered(boolean entered)
	{
		if (entered != this.entered)
		{
			this.entered = entered;
			rebuild();
		}
	}

	void setSettings(boolean drops, boolean flips)
	{
		if (drops != this.drops || flips != this.flips)
		{
			this.drops = drops;
			this.flips = flips;
			rebuild();
		}
	}

	private void finish()
	{
		finished = true;
		onFinished.run();
		rebuild();
	}

	private void rebuild()
	{
		removeAll();
		final List<Step> steps = Arrays.asList(
			new Step("Connect RuneLite", "", true, null),
			new Step("Sync your character", "Log in and press Sync now.", synced, null),
			new Step("Enter a competition", "Race other players for Journey XP and prizes.", entered, "/events"),
			new Step("Share your big drops", "Turn on \"Post big drops\" in the ScapePath settings.", drops, null),
			new Step("Track your flips", "See what to sell for. Turn on \"Track my flips\" in the settings. Needs Pro.", flips, null));
		final long done = steps.stream().filter(Step::isDone).count();
		if (!finished && done == steps.size())
		{
			finished = true;
			onFinished.run();
		}
		setVisible(shown && !finished);
		if (!finished)
		{
			add(Ui.section("Getting started"));
			final JPanel card = Ui.card(null);
			card.add(Ui.line(done + " of " + steps.size() + " done", Color.WHITE));
			card.add(Ui.gap(4));
			card.add(new Ui.Bar(done / (double) steps.size(), Ui.GOLD));
			card.add(Ui.gap(8));
			for (Step s : steps)
			{
				card.add(step(s));
				card.add(Ui.gap(6));
			}
			final JButton hide = Ui.plain("Hide this", this::finish);
			hide.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
			card.add(hide);
			add(card);
		}
		revalidate();
		repaint();
	}

	private JPanel step(Step s)
	{
		final JPanel text = Ui.column();
		text.add(Ui.bold(s.title, s.done ? Ui.MUTED : Color.WHITE));
		if (!s.done)
		{
			text.add(Ui.wrapped(s.how, Ui.MUTED, Ui.TEXT_BY_TICK));
			if (s.path != null)
			{
				text.add(Ui.gap(3));
				text.add(Ui.plain("See what's on", () -> browser.accept(ScapePath.API_BASE_URL + s.path)));
			}
		}
		return Ui.beside(text, Ui.tick(s.done));
	}
}
