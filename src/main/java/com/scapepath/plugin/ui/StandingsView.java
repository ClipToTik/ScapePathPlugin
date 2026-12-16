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
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import javax.annotation.Nullable;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * The duel and competition cards under the sync button. Everything here comes from the last
 * {@link UpdatesView}, except that XP races also count XP gained since then, read from the
 * local snapshot. EDT only.
 */
class StandingsView extends JPanel
{
	/** The website's gold, and its green and red. */
	static final Color GOLD = new Color(0xE0, 0xB0, 0x32);
	private static final Color AHEAD = new Color(0x4A, 0xDE, 0x80);
	private static final Color BEHIND = new Color(0xF8, 0x71, 0x71);
	private static final Color MUTED = Color.LIGHT_GRAY;
	private static final Color CARD = ColorScheme.DARKER_GRAY_COLOR;

	private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9-]{1,64}");

	private UpdatesView view = UpdatesView.of(UpdatesView.Status.WAITING_FOR_LOGIN);
	private Map<String, Integer> xpBySkill = Collections.emptyMap();
	private Function<String, BufferedImage> skillIcons = skill -> null;
	private Consumer<String> browser = url -> { };
	private Supplier<Instant> clock = Instant::now;

	/** Re-reads the lines that count XP live, without rebuilding the cards. */
	private final List<Runnable> liveLines = new ArrayList<>();

	StandingsView()
	{
		setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
		setOpaque(false);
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
		view = next;
		rebuild();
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

	void rebuild()
	{
		removeAll();
		liveLines.clear();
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
				message("This character isn't linked to your ScapePath account yet. To link it, disconnect, "
					+ "then get a code for it at scapepath.com/runelite.");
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
		final JPanel card = card(null);
		card.add(wrapped(text, MUTED));
		add(card);
	}

	private void cards(PluginUpdates u)
	{
		if (u.getDuel() != null)
		{
			add(title("This week's duel"));
			add(duel(u.getDuel()));
		}
		else
		{
			add(title("Duel"));
			final JPanel card = card("/events");
			card.add(wrapped("No duel this week. New rivals are picked every Monday.", MUTED));
			add(card);
		}
		if (u.getLastDuel() != null)
		{
			add(Box.createVerticalStrut(4));
			add(lastDuel(u.getLastDuel()));
		}

		section("Competitions", u, Phase.LIVE);
		section("Starting soon", u, Phase.UPCOMING);
		section("Just finished", u, Phase.FINISHED);
		if (u.getCompetitions().stream().noneMatch(c -> c.getPhase() == Phase.LIVE))
		{
			add(Box.createVerticalStrut(6));
			add(wrapped("No competitions are running right now.", MUTED));
		}

		add(Box.createVerticalStrut(8));
		final JButton open = new JButton("Open competitions");
		open.setAlignmentX(Component.LEFT_ALIGNMENT);
		open.setMaximumSize(new Dimension(Integer.MAX_VALUE, open.getPreferredSize().height));
		open.setToolTipText("Opens scapepath.com in your browser");
		open.addActionListener(e -> browser.accept(ScapePath.API_BASE_URL + "/events"));
		add(open);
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
		add(title(name));
		for (int i = 0; i < shown.size(); i++)
		{
			if (i > 0)
			{
				add(Box.createVerticalStrut(4));
			}
			add(competition(shown.get(i)));
		}
	}

	private JPanel duel(Duel d)
	{
		final JPanel card = card("/events");
		final String cb = d.getRivalCombatLevel() == null ? "" : " (level-" + d.getRivalCombatLevel() + ")";
		card.add(row(d.getYourName(), Color.WHITE, number(d.getYourScore()), Color.WHITE));
		card.add(row(d.getRivalName() + cb, MUTED, number(d.getRivalScore()), MUTED));
		card.add(Box.createVerticalStrut(4));
		card.add(new ScoreBar(d.getYourScore(), d.getRivalScore()));
		card.add(Box.createVerticalStrut(4));

		final long lead = d.getLead();
		final String unit = "XP".equals(d.getMeasure()) ? "XP" : lead == 1 || lead == -1 ? "kill" : "kills";
		card.add(line(lead == 0 ? "You're level" : (lead > 0 ? "Ahead by " : "Behind by ") + number(Math.abs(lead)) + " " + unit,
			lead == 0 ? Color.WHITE : lead > 0 ? AHEAD : BEHIND));
		card.add(line("Most " + d.getMeasure() + " wins", MUTED));
		if (d.getEndsAt() != null)
		{
			card.add(line(ends(d.getEndsAt()), MUTED));
		}
		return card;
	}

	private JPanel lastDuel(Duel d)
	{
		final JPanel card = card("/events");
		final long lead = d.getLead();
		card.add(wrapped("Last week: " + (lead == 0 ? "drew with " : lead > 0 ? "beat " : "lost to ") + d.getRivalName(),
			lead > 0 ? AHEAD : Color.WHITE));
		if (d.getReward() != null && d.getReward() > 0)
		{
			card.add(line("+" + number(d.getReward()) + " Journey XP", GOLD));
		}
		return card;
	}

	private JPanel competition(Competition c)
	{
		final JPanel card = card(SAFE_ID.matcher(c.getId()).matches() ? "/events/" + c.getId() : "/events");
		card.add(heading(c));
		card.add(Box.createVerticalStrut(2));

		final Entry you = c.getYou();
		if (c.getPhase() == Phase.FINISHED)
		{
			card.add(line("You finished " + placeOf(you), Color.WHITE));
			if (c.getEarned() != null && c.getEarned() > 0)
			{
				card.add(line("+" + number(c.getEarned()) + " Journey XP", GOLD));
			}
			return card;
		}

		if (c.getPhase() == Phase.LIVE && you != null)
		{
			card.add(line((you.getClan() == null ? "You're " : you.getClan() + " is ") + placeOf(you), AHEAD));
			final JLabel gained = line("", Color.WHITE);
			card.add(gained);
			final JLabel gap = you.getToNextPlace() == null ? null : line("", MUTED);
			if (gap != null)
			{
				card.add(gap);
			}
			final Runnable refresh = () ->
			{
				final long now = gainedNow(c, you);
				gained.setText((you.getClan() == null ? "" : "You: ") + number(now) + " " + c.getMeasure() + " gained");
				if (gap != null)
				{
					final long left = you.getToNextPlace() - (now - you.getGained());
					gap.setText(left > 0 ? number(left) + " " + c.getMeasure() + " to #" + (you.getPlace() - 1)
						: "Enough for #" + (you.getPlace() - 1) + " at next update");
				}
			};
			refresh.run();
			liveLines.add(refresh);
		}
		else if (you != null)
		{
			card.add(line("You're entered", AHEAD));
		}
		else if (c.getEnteredAs() != null)
		{
			card.add(wrapped("Entered as " + c.getEnteredAs(), MUTED));
		}
		else
		{
			card.add(line("Not entered. Click to join", GOLD));
		}

		if (c.getPrize() != null)
		{
			card.add(wrapped(c.getPrize(), GOLD));
		}
		else if (c.getFirstReward() != null && c.getFirstReward() > 0)
		{
			card.add(line("1st: " + number(c.getFirstReward()) + " Journey XP", GOLD));
		}
		final Instant when = c.getPhase() == Phase.UPCOMING ? c.getStartsAt() : c.getEndsAt();
		if (when != null)
		{
			card.add(line(c.getPhase() == Phase.UPCOMING ? "Starts in " + span(when) : ends(when), MUTED));
		}
		return card;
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
		return "#" + number(you.getPlace()) + " of " + number(you.getEntrants());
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

	private static String number(long n)
	{
		return String.format(Locale.US, "%,d", n);
	}

	// --- building blocks ---------------------------------------------------------------

	private static JLabel title(String text)
	{
		final JLabel label = new JLabel(text);
		label.setFont(FontManager.getRunescapeBoldFont());
		label.setForeground(GOLD);
		label.setAlignmentX(Component.LEFT_ALIGNMENT);
		label.setBorder(BorderFactory.createEmptyBorder(8, 0, 4, 0));
		return label;
	}

	/** A gold-edged card; with a path, clicking it opens that page of the website. */
	private JPanel card(@Nullable String path)
	{
		final JPanel card = new JPanel()
		{
			@Override
			public Dimension getMaximumSize()
			{
				return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
			}
		};
		card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
		card.setBackground(CARD);
		card.setAlignmentX(Component.LEFT_ALIGNMENT);
		card.setBorder(BorderFactory.createCompoundBorder(
			BorderFactory.createMatteBorder(0, 2, 0, 0, GOLD),
			BorderFactory.createEmptyBorder(6, 8, 6, 8)));
		if (path != null)
		{
			card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
			card.setToolTipText("Open on scapepath.com");
			card.addMouseListener(new MouseAdapter()
			{
				@Override
				public void mouseClicked(MouseEvent e)
				{
					browser.accept(ScapePath.API_BASE_URL + path);
				}

				@Override
				public void mouseEntered(MouseEvent e)
				{
					card.setBackground(ColorScheme.DARKER_GRAY_HOVER_COLOR);
				}

				@Override
				public void mouseExited(MouseEvent e)
				{
					card.setBackground(CARD);
				}
			});
		}
		return card;
	}

	private Component heading(Competition c)
	{
		final JPanel row = new JPanel(new BorderLayout(6, 0));
		row.setOpaque(false);
		row.setAlignmentX(Component.LEFT_ALIGNMENT);
		final BufferedImage icon = c.getSkill() == null ? null : skillIcons.apply(c.getSkill());
		if (icon != null)
		{
			final JLabel image = new JLabel(new ImageIcon(icon));
			image.setVerticalAlignment(JLabel.TOP);
			row.add(image, BorderLayout.WEST);
		}
		final JTextArea name = wrapped(c.getTitle(), Color.WHITE);
		name.setFont(FontManager.getRunescapeBoldFont());
		row.add(name, BorderLayout.CENTER);
		return row;
	}

	private static Component row(String left, Color leftColor, String right, Color rightColor)
	{
		final JPanel row = new JPanel(new BorderLayout(6, 0));
		row.setOpaque(false);
		row.setAlignmentX(Component.LEFT_ALIGNMENT);
		// The name gives way first: a score is never cut short.
		row.add(line(left, leftColor), BorderLayout.CENTER);
		row.add(line(right, rightColor), BorderLayout.EAST);
		row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
		return row;
	}

	private static JLabel line(String text, Color color)
	{
		final JLabel label = new JLabel(text);
		label.setFont(FontManager.getRunescapeFont());
		label.setForeground(color);
		label.setAlignmentX(Component.LEFT_ALIGNMENT);
		return label;
	}

	/** Text that wraps to whatever width it is given, and lets clicks through to its card. */
	private static JTextArea wrapped(String text, Color color)
	{
		final JTextArea area = new JTextArea(text)
		{
			@Override
			public boolean contains(int x, int y)
			{
				return false;
			}

			@Override
			public Dimension getMaximumSize()
			{
				return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
			}
		};
		area.setLineWrap(true);
		area.setWrapStyleWord(true);
		area.setEditable(false);
		area.setFocusable(false);
		area.setOpaque(false);
		area.setBorder(null);
		final Font font = FontManager.getRunescapeFont();
		area.setFont(font);
		area.setForeground(color);
		area.setAlignmentX(Component.LEFT_ALIGNMENT);
		// Swing only knows how tall wrapped text is once it knows how wide it is.
		area.setSize(170, Short.MAX_VALUE);
		return area;
	}

	/** Both scores as shares of one bar. */
	private static final class ScoreBar extends JPanel
	{
		private final double share;

		ScoreBar(long you, long rival)
		{
			final long total = Math.max(0, you) + Math.max(0, rival);
			share = total == 0 ? 0.5 : Math.max(0, you) / (double) total;
			setOpaque(false);
			setAlignmentX(Component.LEFT_ALIGNMENT);
			setPreferredSize(new Dimension(10, 6));
			setMinimumSize(new Dimension(10, 6));
			setMaximumSize(new Dimension(Integer.MAX_VALUE, 6));
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			final int yours = (int) Math.round(getWidth() * share);
			g.setColor(ColorScheme.MEDIUM_GRAY_COLOR);
			g.fillRect(0, 0, getWidth(), getHeight());
			g.setColor(GOLD);
			g.fillRect(0, 0, yours, getHeight());
		}
	}
}
