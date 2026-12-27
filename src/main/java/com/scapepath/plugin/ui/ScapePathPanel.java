/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.ui;

import com.scapepath.plugin.ScapePath;
import com.scapepath.plugin.connection.ConnectionState;
import com.scapepath.plugin.snapshot.AccountSnapshot;
import com.scapepath.plugin.snapshot.CollectedSection;
import com.scapepath.plugin.snapshot.SnapshotSectionType;
import com.scapepath.plugin.snapshot.data.IdentityData;
import com.scapepath.plugin.snapshot.data.SkillData;
import com.scapepath.plugin.snapshot.data.SkillsData;
import com.scapepath.plugin.updates.PluginUpdates;
import com.scapepath.plugin.updates.UpdatesView;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import net.runelite.client.ui.PluginPanel;
import net.runelite.client.util.ImageUtil;

/**
 * ScapePath side panel: the connection and sync controls, the first things to do, the
 * player's flips, duel and competitions, then what is shared.
 *
 * <p>The rich account state (skills, quests, diaries, combat achievements, bank, …) is
 * synchronized to the ScapePath website and deliberately not mirrored here.</p>
 *
 * <p>The panel uses RuneLite's native {@link PluginPanel} wrapping (fixed sidebar width,
 * vertical scrollbar as-needed, no horizontal scroll). All mutation happens on the Swing EDT.
 * Gaining XP only rewrites the lines that count it, so play never churns the UI.</p>
 */
public class ScapePathPanel extends PluginPanel
{
	/** "Connected" confirmation colour and error colour, defined once. */
	private static final Color CONNECTED_GREEN = new Color(0x4C, 0xAF, 0x50);
	private static final Color ERROR_RED = new Color(0xD0, 0x60, 0x60);

	/**
	 * Core third-party disclosure, shown verbatim in the disconnected connection view.
	 * Kept as constants (not paraphrased) so the exact wording is auditable and testable.
	 */
	private static final String DISCLOSURE_1 =
		"ScapePath is a third-party OSRS progression companion. Connecting is optional and "
			+ "allows this plugin to securely sync your own account data to ScapePath over HTTPS.";
	private static final String DISCLOSURE_2 =
		"Data may include: skills, quests, achievement diaries, combat achievements, inventory, "
			+ "equipment, bank contents, and wealth information.";
	private static final String DISCLOSURE_3 =
		"No Jagex credentials, passwords, or cookies are transmitted.";
	private static final String DISCLOSURE_4 =
		"By connecting, you authorize ScapePath to receive this information from this plugin. "
			+ "You can disconnect at any time.";

	private static final String FLIPS_NEED_PRO =
		"Track my flips needs ScapePath Pro, so no offers were saved. The plugin checks again after an hour.";

	/** Account state that may be transmitted, listed in the "Data shared" disclosure. */
	private static final String[] SHARED_ITEMS = {
		"Skills and XP",
		"Quests and quest points",
		"Achievement diaries",
		"Combat achievements",
		"Inventory",
		"Equipment",
		"Bank contents",
		"Wealth information",
		"RSN / account metadata required for account association",
		"Your Grand Exchange offers and the trades in your history tab, only while \"Track my flips\" is on",
	};

	/** Categories that are never transmitted, listed in the "Data shared" disclosure. */
	private static final String[] NOT_SHARED_ITEMS = {
		"Jagex credentials",
		"RuneLite credentials",
		"Passwords",
		"Cookies",
		"Session tokens",
		"Other players' information",
		"Gameplay inputs",
		"Keystrokes",
		"Mouse activity",
		"Files from your computer",
		"Telemetry",
		"Advertising / analytics data",
	};

	/** Swing draws a CSS px about 1.3 wide, so this fills the panel without being cut off. */
	private static final int NOTE_WIDTH = 140;
	private static final int STEP_WIDTH = 118;

	/** How often "2 minutes ago" and "Ends in 3h" are redrawn while the panel is on screen. */
	private static final int CLOCK_MILLIS = 30_000;

	/** Everything in the panel, top to bottom. These parts stay; only what is in them is redrawn. */
	private final JPanel all = Ui.column();
	/** "Synced 2 minutes ago", while connected. */
	private JLabel syncLine;

	private AccountSnapshot lastSnapshot;

	/** Connection controls (link/sync/disconnect); rebuilt on each connection update. */
	private final JPanel connectionPanel = new JPanel();

	/** Duel and competitions; shown only while connected. */
	private final StandingsView standings = new StandingsView();
	private final FlipsView flips = new FlipsView();
	private final GettingStartedView started = new GettingStartedView();
	/** Where to go on the website from here. */
	private final JPanel explore = Ui.column();
	/** One field for good, so redrawing the panel never loses a half-typed code. */
	private final JTextField codeField = new JTextField();
	private java.util.function.Consumer<String> browser = url -> { };

	private final Timer clock = new Timer(CLOCK_MILLIS, e -> refreshTimes());

	private java.util.function.Consumer<String> connectHandler = code -> { };
	private Runnable syncHandler = () -> { };
	private Runnable disconnectHandler = () -> { };

	/** Remembers the data-disclosure block's expanded/collapsed state across re-renders. */
	private final Map<String, Boolean> collapsed = new HashMap<>();

	// Latest connection view state (rendered by rebuildConnection on the EDT).
	private ConnectionState connState = ConnectionState.DISCONNECTED;
	private boolean connLinked;
	private Instant connLastSync;
	private String connError;
	private boolean flipsNeedPro;
	private boolean flipsTracked;
	private boolean syncEnabled;
	private boolean dropsPosted;
	private PluginUpdates.Flips latestFlips;

	public ScapePathPanel()
	{
		// wrap=true: RuneLite provides the scroll pane, fixed width, and viewport-managed
		// height. Do NOT override the layout/border it sets up.
		super(true);

		all.add(header());

		connectionPanel.setLayout(new BoxLayout(connectionPanel, BoxLayout.Y_AXIS));
		connectionPanel.setOpaque(false);
		connectionPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
		codeField.setMaximumSize(new Dimension(Integer.MAX_VALUE, codeField.getPreferredSize().height + 4));
		codeField.setAlignmentX(Component.LEFT_ALIGNMENT);
		codeField.setToolTipText("Paste your one-time ScapePath connection code — not a password or login");
		// Enter in the field connects, same as the button.
		codeField.addActionListener(e -> connectHandler.accept(codeField.getText()));
		explore.add(Ui.section("On the website"));
		link("What to do next", "Picked for your account", "/dashboard");
		link("Goals", "Plan your next one", "/planner");
		link("GE flipping", "What to buy and sell", "/flipping");
		link("Friends and drops", "See what they're up to", "/feed");
		all.add(connectionPanel);
		all.add(started);
		all.add(flips);
		all.add(standings);
		all.add(explore);

		// What is and is not shared. Last, so the controls and standings stay above it.
		final JPanel disclosure = new JPanel();
		disclosure.setLayout(new BoxLayout(disclosure, BoxLayout.Y_AXIS));
		disclosure.setOpaque(false);
		disclosure.setAlignmentX(Component.LEFT_ALIGNMENT);
		addDataDisclosure(disclosure);
		all.add(disclosure);
		add(all);

		rebuildConnection();
	}

	/** The clock only runs while the panel is actually on screen. */
	@Override
	public void addNotify()
	{
		super.addNotify();
		refreshTimes();
		clock.start();
	}

	@Override
	public void removeNotify()
	{
		clock.stop();
		super.removeNotify();
	}

	void refreshTimes()
	{
		if (connLinked)
		{
			syncLine.setText(syncStatusText());
			standings.refreshTimes();
		}
	}

	/** Change the panel from any thread, without moving what the player is looking at. */
	private void change(Runnable change)
	{
		SwingUtilities.invokeLater(() ->
		{
			final JViewport viewport = getScrollPane().getViewport();
			final int top = viewport.getViewPosition().y;
			final Component reading = top == 0 ? null : partAt(viewport, top);
			final int into = reading == null ? 0 : top - topOf(viewport, reading);
			change.run();
			if (reading != null && reading.isVisible() && !getScrollPane().isValid())
			{
				// Twice: wrapped text only knows its height once it has been given its real width.
				getScrollPane().validate();
				invalidateText(all);
				getScrollPane().validate();
				final int lowest = Math.max(0, viewport.getView().getHeight() - viewport.getHeight());
				final int now = Math.min(lowest, topOf(viewport, reading) + into);
				viewport.setViewPosition(new Point(0, now));
			}
		});
	}

	private static void invalidateText(Container in)
	{
		for (Component c : in.getComponents())
		{
			if (c instanceof JTextArea)
			{
				c.invalidate();
			}
			else if (c instanceof Container)
			{
				invalidateText((Container) c);
			}
		}
	}

	private Component partAt(JViewport viewport, int y)
	{
		for (Component part : all.getComponents())
		{
			if (part.isVisible() && topOf(viewport, part) + part.getHeight() > y)
			{
				return part;
			}
		}
		return null;
	}

	private static int topOf(JViewport viewport, Component part)
	{
		return SwingUtilities.convertPoint(part, 0, 0, viewport.getView()).y;
	}

	/** Where the pictures come from and where clicks go. */
	public void setHelpers(java.util.function.Function<String, BufferedImage> skillIcons,
		java.util.function.BiConsumer<Integer, JLabel> itemIcons, java.util.function.Consumer<String> browser)
	{
		this.browser = browser;
		flips.setHelpers(itemIcons, browser);
		started.setBrowser(browser);
		standings.setSkillIcons(skillIcons);
		standings.setBrowser(browser);
	}

	/** Show new standings. Safe to call from any thread. */
	public void updateStandings(UpdatesView view)
	{
		change(() ->
		{
			standings.setView(view);
			final PluginUpdates u = view.getUpdates();
			// Off means off, even while the website still remembers the last offers.
			this.latestFlips = u == null ? null : u.getFlips();
			showFlips();
			if (u != null)
			{
				started.setEntered(u.getCompetitions().stream().anyMatch(c -> c.getYou() != null || c.getEnteredAs() != null));
			}
		});
	}

	private void showFlips()
	{
		flips.setFlips(connLinked && flipsTracked && !flipsNeedPro ? latestFlips : null);
	}

	/** The switches in the ScapePath settings, for the first-time steps. Safe to call from any thread. */
	public void updateSettings(boolean sync, boolean drops, boolean trackFlips)
	{
		change(() ->
		{
			this.syncEnabled = sync;
			this.flipsTracked = trackFlips;
			started.setSettings(drops, trackFlips && !flipsNeedPro);
			this.dropsPosted = drops;
			showFlips();
			rebuildConnection();
		});
	}

	/** Whether the first-time steps are over, and who remembers it. Call before the panel is shown. */
	public void setGettingStarted(boolean finished, Runnable onFinished)
	{
		started.setFinished(finished, onFinished);
	}

	/** Wire the connection controls to the ConnectionManager (via the plugin). */
	public void setConnectionHandlers(java.util.function.Consumer<String> onConnect,
		Runnable onSync, Runnable onDisconnect)
	{
		this.connectHandler = onConnect == null ? code -> { } : onConnect;
		this.syncHandler = onSync == null ? () -> { } : onSync;
		this.disconnectHandler = onDisconnect == null ? () -> { } : onDisconnect;
	}

	/** Update the connection area. Safe to call from any thread. */
	public void updateConnection(ConnectionState state, boolean linked, Instant lastSync, String error)
	{
		change(() -> {
			this.connState = state == null ? ConnectionState.DISCONNECTED : state;
			this.connLinked = linked;
			this.connLastSync = lastSync;
			this.connError = error;
			started.setSynced(lastSync != null);
			showFlips();
			rebuildConnection();
		});
	}

	/** Say, or stop saying, that "Track my flips" needs Pro. Safe to call from any thread. */
	public void updateFlipsNeedPro(boolean needed)
	{
		change(() -> {
			this.flipsNeedPro = needed;
			started.setSettings(dropsPosted, flipsTracked && !needed);
			showFlips();
			rebuildConnection();
		});
	}

	private void rebuildConnection()
	{
		connectionPanel.removeAll();
		standings.setVisible(connLinked);
		explore.setVisible(connLinked);
		// The first-time steps start once there is a connection.
		started.setShown(connLinked);
		if (connLinked)
		{
			connectionPanel.add(connectedCard());
		}
		else
		{
			welcome();
		}
		connectionPanel.revalidate();
		connectionPanel.repaint();
	}

	private JPanel connectedCard()
	{
		final JPanel card = Ui.card(null);
		final String rsn = currentRsn();
		final JPanel text = Ui.column();
		text.add(Ui.bold(rsn == null ? "Connected" : rsn, Color.WHITE));
		syncLine = Ui.line(syncStatusText(), rsn == null ? CONNECTED_GREEN : Ui.MUTED);
		if (rsn != null)
		{
			text.add(Ui.line("Connected", CONNECTED_GREEN));
		}
		text.add(syncLine);
		card.add(Ui.beside(text, Ui.dot(connState == ConnectionState.OFFLINE ? ERROR_RED : CONNECTED_GREEN)));
		card.add(Ui.gap(7));
		card.add(Ui.primary("Sync now", () -> syncHandler.run()));
		card.add(Ui.gap(4));
		card.add(Ui.plain("Disconnect", () -> disconnectHandler.run()));
		if (flipsNeedPro)
		{
			card.add(Ui.gap(6));
			card.add(Ui.wrapped(FLIPS_NEED_PRO, Ui.GOLD, Ui.TEXT));
		}
		error(card);
		return card;
	}

	/** What a first-time player sees: what it does, what it shares, then how to connect. */
	private void welcome()
	{
		final JPanel hello = Ui.card(null);
		hello.add(Ui.wrapped("Always know what to do next.", Color.WHITE, Ui.TEXT));
		hello.add(Ui.gap(6));
		for (String s : new String[]{"Goals picked for your account", "Weekly duels and competitions", "A sell price for every flip (Pro)"})
		{
			hello.add(Ui.beside(Ui.wrapped(s, Ui.MUTED, Ui.TEXT_BY_DOT), Ui.dot(Ui.GOLD)));
			hello.add(Ui.gap(3));
		}
		connectionPanel.add(hello);

		connectionPanel.add(Ui.section("Before you connect"));
		final JPanel about = Ui.card(null);
		// Core disclosure (verbatim), always shown above the Connect button.
		about.add(note(DISCLOSURE_1));
		about.add(Ui.gap(5));
		about.add(note(DISCLOSURE_2));
		about.add(Ui.gap(5));
		about.add(note(DISCLOSURE_3));
		about.add(Ui.gap(5));
		about.add(note(DISCLOSURE_4));
		connectionPanel.add(about);

		connectionPanel.add(Ui.section("Connect in 3 steps"));
		final JPanel steps = Ui.card(null);
		steps.add(Ui.beside(note("Turn on \"Enable account data sync\" in the ScapePath settings here in RuneLite.", STEP_WIDTH), Ui.tick(syncEnabled)));
		steps.add(Ui.gap(7));
		steps.add(Ui.beside(note("Get a one-time code at scapepath.com/runelite.", STEP_WIDTH), Ui.tick(false)));
		steps.add(Ui.gap(4));
		steps.add(Ui.plain("Get my code", () -> browser.accept(ScapePath.API_BASE_URL + "/runelite")));
		steps.add(Ui.gap(7));
		steps.add(Ui.beside(note("Log in to your character and enter the code here.", STEP_WIDTH), Ui.tick(false)));
		steps.add(Ui.gap(4));
		steps.add(codeField);
		steps.add(Ui.gap(5));
		final boolean connecting = connState == ConnectionState.CONNECTING;
		final JButton connect = Ui.primary(connecting ? "Connecting…" : "Connect", () -> connectHandler.accept(codeField.getText()));
		connect.setEnabled(!connecting);
		steps.add(connect);
		error(steps);
		connectionPanel.add(steps);
	}

	private void error(JPanel card)
	{
		if (connError != null && !connError.isEmpty())
		{
			card.add(Ui.gap(6));
			card.add(Ui.wrapped(connError, Ui.BAD, Ui.TEXT));
		}
	}

	private void link(String title, String about, String path)
	{
		final JPanel card = Ui.card(() -> browser.accept(ScapePath.API_BASE_URL + path));
		final JPanel text = Ui.column();
		text.add(Ui.bold(title, Color.WHITE));
		text.add(Ui.line(about, Ui.MUTED));
		final JPanel row = Ui.beside(text, null);
		row.add(Ui.chevron(), BorderLayout.EAST);
		card.add(row);
		explore.add(card);
		explore.add(Ui.gap(5));
	}

	/**
	 * Human, non-technical sync status. Never exposes HTTP codes, retry counters, endpoints,
	 * or token details — only what the sync means to the player.
	 */
	private String syncStatusText()
	{
		if (connState == ConnectionState.SYNCING)
		{
			return "Syncing…";
		}
		if (connState == ConnectionState.OFFLINE)
		{
			return "Temporarily unavailable";
		}
		return connLastSync == null ? "Waiting for first sync" : "Synced " + relativeTime(connLastSync);
	}

	/**
	 * The "Data shared with ScapePath" transparency block at the foot of the panel.
	 * Lists precisely what may be transmitted and what never is. Claims here mirror the
	 * serializer and collectors — nothing is asserted that the code does not actually do.
	 */
	private void addDataDisclosure(JPanel parent)
	{
		final JPanel c = collapsibleInto(parent, "Data shared with ScapePath", true);
		c.add(note("Only the local player's own account state is synchronized."));
		c.add(Ui.gap(4));
		c.add(mutedBold("Potentially transmitted:"));
		for (String s : SHARED_ITEMS)
		{
			c.add(note("• " + s));
		}
		c.add(Ui.gap(4));
		c.add(mutedBold("Not transmitted:"));
		for (String s : NOT_SHARED_ITEMS)
		{
			c.add(note("• " + s));
		}
		c.add(Ui.gap(4));
		c.add(note("Bank information follows the plugin's freshness rules: it is included "
			+ "only after you open your bank, cached bank data is marked stale, and it is "
			+ "never fabricated when unavailable."));
		c.add(Ui.gap(4));
		c.add(note("To show your duel, competitions and flips, the plugin asks ScapePath for them every "
			+ "few minutes while you are logged in, sending only your account's ID."));
	}

	/**
	 * Append a collapsible block (clickable header + content panel) to an arbitrary parent,
	 * remembering its expanded/collapsed state in {@link #collapsed}.
	 */
	private JPanel collapsibleInto(JPanel parent, String title, boolean defaultCollapsed)
	{
		final JPanel content = new JPanel();
		content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
		content.setOpaque(false);
		content.setAlignmentX(Component.LEFT_ALIGNMENT);

		final boolean startCollapsed = collapsed.getOrDefault(title, defaultCollapsed);
		content.setVisible(!startCollapsed);

		final JLabel header = new JLabel(arrow(!startCollapsed) + title);
		header.setFont(header.getFont().deriveFont(Font.BOLD));
		header.setForeground(Ui.GOLD);
		header.setAlignmentX(Component.LEFT_ALIGNMENT);
		header.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		header.setBorder(BorderFactory.createEmptyBorder(10, 0, 3, 0));
		header.setMaximumSize(new Dimension(Integer.MAX_VALUE, header.getPreferredSize().height + 13));
		header.setToolTipText("Click to expand or collapse");
		header.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseClicked(MouseEvent e)
			{
				final boolean nowVisible = !content.isVisible();
				content.setVisible(nowVisible);
				collapsed.put(title, !nowVisible);
				header.setText(arrow(nowVisible) + title);
				parent.revalidate();
				parent.repaint();
			}
		});

		parent.add(header);
		parent.add(content);
		return content;
	}

	/** RSN from the latest local snapshot's identity, or null when unknown/logged out. */
	private String currentRsn()
	{
		final IdentityData id = identity();
		return id == null ? null : id.getRsn();
	}

	private IdentityData identity()
	{
		final AccountSnapshot snap = lastSnapshot;
		if (snap == null)
		{
			return null;
		}
		final CollectedSection id = snap.getSection(SnapshotSectionType.IDENTITY);
		return id != null && id.getData() instanceof IdentityData ? (IdentityData) id.getData() : null;
	}

	private static String escapeHtml(String s)
	{
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	/** Update the panel from a snapshot. Safe to call from any thread. */
	public void update(AccountSnapshot snapshot)
	{
		update(snapshot, true);
	}

	/**
	 * Update the panel from a snapshot. Safe to call from any thread.
	 *
	 * @param countXp false on Leagues and other temporary worlds, whose XP isn't the account's
	 */
	public void update(AccountSnapshot snapshot, boolean countXp)
	{
		change(() ->
		{
			final String before = currentRsn();
			this.lastSnapshot = snapshot;
			standings.setXp(countXp ? xpBySkill(snapshot) : Collections.emptyMap());
			// Only the connected view shows the name.
			if (connLinked && !Objects.equals(before, currentRsn()))
			{
				rebuildConnection();
			}
		});
	}

	private static Map<String, Integer> xpBySkill(AccountSnapshot snapshot)
	{
		final CollectedSection s = snapshot == null ? null : snapshot.getSection(SnapshotSectionType.SKILLS);
		if (s == null || !(s.getData() instanceof SkillsData))
		{
			return Collections.emptyMap();
		}
		final Map<String, Integer> xp = new HashMap<>();
		for (SkillData skill : ((SkillsData) s.getData()).getSkills())
		{
			xp.put(skill.getName(), skill.getXp());
		}
		return xp;
	}

	/** Disclosure triangle prefix: ▾ when expanded, ▸ when collapsed. */
	private static String arrow(boolean expanded)
	{
		return expanded ? "▾  " : "▸  ";
	}

	private static String relativeTime(Instant when)
	{
		if (when == null)
		{
			return "—";
		}
		final long seconds = Duration.between(when, Instant.now()).getSeconds();
		if (seconds < 60)
		{
			return seconds <= 1 ? "just now" : seconds + " seconds ago";
		}
		final long minutes = seconds / 60;
		if (minutes < 60)
		{
			return minutes + (minutes == 1 ? " minute ago" : " minutes ago");
		}
		final long hours = minutes / 60;
		return hours + (hours == 1 ? " hour ago" : " hours ago");
	}

	// --- Small UI building blocks -----------------------------------------------------

	private static JPanel header()
	{
		final JPanel text = Ui.column();
		final JLabel name = Ui.bold("ScapePath", Ui.GOLD);
		name.setFont(name.getFont().deriveFont(Font.BOLD, 20f));
		text.add(name);
		text.add(Ui.line("Your OSRS companion", Ui.MUTED));
		final BufferedImage logo = ImageUtil.loadImageResource(ScapePathPanel.class, "/com/scapepath/plugin/icon.png");
		final JPanel row = Ui.beside(text, new JLabel(new ImageIcon(ImageUtil.resizeImage(logo, 34, 34, true))));
		row.setBorder(BorderFactory.createEmptyBorder(2, 2, 9, 0));
		return row;
	}

	/** A bold, muted sub-heading used inside the data-disclosure block. */
	private static JLabel mutedBold(String text)
	{
		final JLabel label = new JLabel(text);
		label.setForeground(Color.LIGHT_GRAY);
		label.setFont(label.getFont().deriveFont(Font.BOLD));
		label.setAlignmentX(Component.LEFT_ALIGNMENT);
		return label;
	}

	private static Component note(String text)
	{
		return note(text, NOTE_WIDTH);
	}

	private static Component note(String text, int width)
	{
		// HTML-wrap so long notes wrap to the fixed panel width instead of being clipped or
		// forcing horizontal overflow. See NOTE_WIDTH.
		final JLabel label = new JLabel(
			"<html><body style='width:" + width + "px'>"
				+ escapeHtml(text) + "</body></html>");
		label.setForeground(Color.LIGHT_GRAY);
		label.setAlignmentX(Component.LEFT_ALIGNMENT);
		label.setMaximumSize(new Dimension(Integer.MAX_VALUE, label.getPreferredSize().height));
		return label;
	}
}
