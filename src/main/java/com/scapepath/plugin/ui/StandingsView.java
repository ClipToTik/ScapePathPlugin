/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.ui;

import com.scapepath.plugin.ScapePath;
import com.scapepath.plugin.updates.PluginUpdates;
import com.scapepath.plugin.updates.PluginUpdates.Competition;
import com.scapepath.plugin.updates.PluginUpdates.Duel;
import com.scapepath.plugin.updates.PluginUpdates.Entry;
import com.scapepath.plugin.updates.PluginUpdates.Phase;
import com.scapepath.plugin.updates.UpdatesView;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import net.runelite.client.ui.FontManager;

/**
 * The duel and competition cards under the sync button. Everything here comes from the last
 * {@link UpdatesView}, except that XP races also count XP gained since then, read from the
 * local snapshot. EDT only.
 */
class StandingsView extends JPanel
{
	private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9-]{1,64}");

	private UpdatesView view = UpdatesView.of(UpdatesView.Status.WAITING_FOR_LOGIN);
	private Map<String, Integer> xpBySkill = Collections.emptyMap();
	private Function<String, BufferedImage> skillIcons = skill -> null;
	private Consumer<String> browser = url -> { };
	private Supplier<Instant> clock = Instant::now;

	/** Re-reads the lines that count XP live, without rebuilding the cards. */
	private final List<Runnable> liveLines = new ArrayList<>();
	/** The same for the lines that say how long is left. */
	private final List<Runnable> timeLines = new ArrayList<>();

	StandingsView()
	{
		setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
		setOpaque(false);
		setAlignmentX(LEFT_ALIGNMENT);
		rebuild();
	}

	void setSkillIcons(Function<String, BufferedImage> skillIcons)
	{
		this.skillIcons = skillIcons;
	}

	void setBrowser(Consumer<String> browser)
	{
		this.browser = browser;
	}

	/** Test seam. */
	void setClock(Supplier<Instant> clock)
	{
		this.clock = clock;
	}

	void setView(UpdatesView next)
	{
		if (!next.equals(view))
		{
			view = next;
			rebuild();
		}
	}

	/** XP per skill as the game shows it now; empty when it must not be counted. */
	void setXp(Map<String, Integer> xp)
	{
		if (!xp.equals(xpBySkill))
		{
			xpBySkill = xp;
			liveLines.forEach(Runnable::run);
		}
	}

	void refreshTimes()
	{
		timeLines.forEach(Runnable::run);
	}

	private JLabel timeLine(Supplier<String> text)
	{
		final JLabel line = Ui.line(text.get(), Ui.MUTED);
		timeLines.add(() -> line.setText(text.get()));
		return line;
	}

	private void rebuild()
	{
		removeAll();
		liveLines.clear();
		timeLines.clear();
		switch (view.getStatus())
		{
			case READY:
				cards(view.getUpdates());
				break;
			case LOADING:
				message("Checking your duel and competitions…");
				break;
			case SYNC_OFF:
				message("Turn on \"Enable account data sync\" in the ScapePath settings to see your duel and competitions.");
				break;
			case NOT_LINKED:
				message("This character isn't on your ScapePath account yet. Press Sync now to add it.");
				break;
			case UNAVAILABLE:
				message("ScapePath can't show your duel and competitions right now. Trying again in a few minutes.");
				break;
			case WAITING_FOR_LOGIN:
			default:
				message("Log in to see your duel and competitions.");
				break;
		}
		revalidate();
		repaint();
	}

	private void message(String text)
	{
		add(Ui.section("Duel and competitions"));
		final JPanel card = Ui.card(null);
		card.add(Ui.wrapped(text, Ui.MUTED, Ui.TEXT));
		add(card);
	}

	private void cards(PluginUpdates u)
	{
		add(Ui.section("This week's duel"));
		if (u.getDuel() != null)
		{
			add(duel(u.getDuel()));
		}
		else
		{
			final JPanel card = Ui.card(open("/events"));
			card.add(Ui.wrapped("No duel this week. New rivals are picked every Monday.", Ui.MUTED, Ui.TEXT));
			add(card);
		}
		if (u.getLastDuel() != null)
		{
			add(Ui.gap(5));
			add(lastDuel(u.getLastDuel()));
		}

		section("Competitions", u, Phase.LIVE);
		if (u.getCompetitions().stream().noneMatch(c -> c.getPhase() == Phase.LIVE))
		{
			add(Ui.section("Competitions"));
			final JPanel card = Ui.card(open("/events"));
			card.add(Ui.wrapped("Nothing is running right now.", Ui.MUTED, Ui.TEXT));
			add(card);
		}
		section("Starting soon", u, Phase.UPCOMING);
		section("Just finished", u, Phase.FINISHED);

		add(Ui.gap(8));
		add(Ui.plain("All competitions", open("/events")));
	}

	private Runnable open(String path)
	{
		return () -> browser.accept(ScapePath.API_BASE_URL + path);
	}

	private void section(String name, PluginUpdates u, Phase phase)
	{
		final List<Competition> shown = new ArrayList<>();
		// The ones you're in come first.
		u.getCompetitions().stream().filter(c -> c.getPhase() == phase && c.getYou() != null).forEach(shown::add);
		u.getCompetitions().stream().filter(c -> c.getPhase() == phase && c.getYou() == null)
			// Someone else's finished race is of no use here.
			.filter(c -> phase != Phase.FINISHED).forEach(shown::add);
		if (shown.isEmpty())
		{
			return;
		}
		add(Ui.section(name));
		for (int i = 0; i < shown.size(); i++)
		{
			if (i > 0)
			{
				add(Ui.gap(5));
			}
			add(competition(shown.get(i)));
		}
	}

	private JPanel duel(Duel d)
	{
		final JPanel card = Ui.card(open("/events"));
		final long lead = d.getLead();
		final String unit = "XP".equals(d.getMeasure()) ? "XP" : lead == 1 || lead == -1 ? "kill" : "kills";
		card.add(Ui.bold(lead == 0 ? "You're level" : (lead > 0 ? "Ahead by " : "Behind by ") + Ui.number(Math.abs(lead)) + " " + unit,
			lead == 0 ? Color.WHITE : lead > 0 ? Ui.GOOD : Ui.BAD));
		card.add(Ui.gap(5));

		final long total = Math.max(0, d.getYourScore()) + Math.max(0, d.getRivalScore());
		card.add(new Ui.Bar(total == 0 ? 0.5 : Math.max(0, d.getYourScore()) / (double) total, Ui.GOLD));
		card.add(Ui.gap(5));
		card.add(Ui.ends(Ui.line(d.getYourName(), Color.WHITE), Ui.bold(Ui.number(d.getYourScore()), Ui.GOLD)));
		final String cb = d.getRivalCombatLevel() == null ? "" : " (level-" + d.getRivalCombatLevel() + ")";
		card.add(Ui.ends(Ui.line(d.getRivalName() + cb, Ui.MUTED), Ui.line(Ui.number(d.getRivalScore()), Ui.MUTED)));
		card.add(Ui.gap(5));
		card.add(Ui.line("Most " + d.getMeasure() + " wins", Ui.MUTED));
		if (d.getEndsAt() != null)
		{
			card.add(timeLine(() -> ends(d.getEndsAt())));
		}
		return card;
	}

	private JPanel lastDuel(Duel d)
	{
		final JPanel card = Ui.card(open("/events"));
		final long lead = d.getLead();
		card.add(Ui.wrapped("Last week: " + (lead == 0 ? "drew with " : lead > 0 ? "beat " : "lost to ") + d.getRivalName(),
			lead > 0 ? Ui.GOOD : Color.WHITE, Ui.TEXT));
		if (d.getReward() != null && d.getReward() > 0)
		{
			card.add(Ui.line("+" + Ui.number(d.getReward()) + " Journey XP", Ui.GOLD));
		}
		return card;
	}

	private JPanel competition(Competition c)
	{
		final Runnable visit = open(SAFE_ID.matcher(c.getId()).matches() ? "/events/" + c.getId() : "/events");
		final Entry you = c.getYou();
		final boolean live = c.getPhase() == Phase.LIVE;
		// The ones you're in stand out.
		final JPanel card = live && you != null ? Ui.card(new Color(0x7A, 0x64, 0x28), visit) : Ui.card(visit);
		card.add(heading(c));
		card.add(Ui.gap(7));

		if (c.getPhase() == Phase.FINISHED)
		{
			card.add(Ui.bold("You finished " + placeOf(you), Color.WHITE));
			if (c.getEarned() != null && c.getEarned() > 0)
			{
				card.add(Ui.line("+" + Ui.number(c.getEarned()) + " Journey XP", Ui.GOLD));
			}
			return card;
		}

		if (live && you != null)
		{
			standing(card, c, you);
		}
		else if (you != null)
		{
			card.add(Ui.bold("You're entered", Ui.GOOD));
		}
		else if (c.getEnteredAs() != null)
		{
			card.add(Ui.wrapped("Entered as " + c.getEnteredAs(), Ui.MUTED, Ui.TEXT));
		}

		if (c.getPrize() != null)
		{
			card.add(Ui.wrapped(c.getPrize(), Ui.GOLD, Ui.TEXT));
		}
		else if (c.getFirstReward() != null && c.getFirstReward() > 0)
		{
			card.add(Ui.line("1st: " + Ui.number(c.getFirstReward()) + " Journey XP", Ui.GOLD));
		}
		if (you == null && c.getEnteredAs() == null)
		{
			card.add(Ui.gap(6));
			card.add(Ui.primary("See and join", visit));
		}
		return card;
	}

	/** Where you stand, counting up as you play. */
	private void standing(JPanel card, Competition c, Entry you)
	{
		// Wraps, so a long clan name never hides the place.
		final JTextArea place = Ui.wrapped((you.getClan() == null ? "You're " : you.getClan() + " is ") + placeOf(you),
			you.getPlace() <= 3 ? Ui.GOLD : Color.WHITE, Ui.TEXT);
		place.setFont(FontManager.getRunescapeBoldFont());
		place.setSize(Ui.TEXT, Short.MAX_VALUE);
		card.add(place);
		final JLabel gained = Ui.line("", Ui.GOOD);
		card.add(gained);
		final boolean chasing = you.getToNextPlace() != null;
		final Ui.Bar bar = new Ui.Bar(1, Ui.GOLD);
		final JLabel gap = Ui.line("", Ui.MUTED);
		card.add(Ui.gap(4));
		if (chasing)
		{
			card.add(bar);
			card.add(Ui.gap(3));
			card.add(gap);
		}
		final Runnable refresh = () ->
		{
			final long now = gainedNow(c, you);
			gained.setText((you.getClan() == null ? "" : "You: ") + Ui.number(now) + " " + c.getMeasure() + " gained");
			if (chasing)
			{
				final long left = you.getToNextPlace() - (now - you.getGained());
				gap.setText(left > 0 ? Ui.number(left) + " " + c.getMeasure() + " to #" + (you.getPlace() - 1)
					: "Enough for #" + (you.getPlace() - 1) + " at next update");
				bar.setShare(left <= 0 ? 1 : now / (double) (now + left));
			}
		};
		refresh.run();
		liveLines.add(refresh);
	}

	/** The website's count, or the game's own when that has moved on since. */
	private long gainedNow(Competition c, Entry you)
	{
		final Integer xp = c.getSkill() == null ? null : xpBySkill.get(c.getSkill());
		return you.getBaseline() == null || xp == null ? you.getGained()
			: Math.max(you.getGained(), xp - you.getBaseline());
	}

	private static String placeOf(Entry you)
	{
		return "#" + Ui.number(you.getPlace()) + " of " + Ui.number(you.getEntrants());
	}

	private String ends(Instant when)
	{
		return clock.get().isBefore(when) ? "Ends in " + span(when) : "Finished, results soon";
	}

	private String span(Instant when)
	{
		final long minutes = Math.max(1, Duration.between(clock.get(), when).toMinutes());
		final long days = minutes / 1440;
		final long hours = minutes / 60 % 24;
		if (days > 0)
		{
			return days + "d " + hours + "h";
		}
		return hours > 0 ? hours + "h " + minutes % 60 + "m" : minutes + "m";
	}

	private JPanel heading(Competition c)
	{
		final BufferedImage icon = c.getSkill() == null ? null : skillIcons.apply(c.getSkill());
		final JPanel text = Ui.column();
		final JTextArea name = Ui.wrapped(c.getTitle(), Color.WHITE, Ui.TEXT_BY_ICON);
		name.setFont(FontManager.getRunescapeBoldFont());
		name.setSize(Ui.TEXT_BY_ICON, Short.MAX_VALUE);
		text.add(name);
		final Instant when = c.getPhase() == Phase.UPCOMING ? c.getStartsAt() : c.getEndsAt();
		if (when != null && c.getPhase() != Phase.FINISHED)
		{
			text.add(timeLine(() -> c.getPhase() == Phase.UPCOMING ? "Starts in " + span(when) : ends(when)));
		}
		return Ui.beside(text, Ui.tile(icon == null ? Ui.cup() : new JLabel(new ImageIcon(icon))));
	}
}
