/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.ui;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Locale;
import javax.annotation.Nullable;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/** What every part of the panel is built from, so it all looks like one thing. */
final class Ui
{
	/** The website's gold, and its green and red. */
	static final Color GOLD = new Color(0xE0, 0xB0, 0x32);
	static final Color GOOD = new Color(0x4A, 0xDE, 0x80);
	static final Color BAD = new Color(0xF8, 0x71, 0x71);
	static final Color MUTED = new Color(0xA5, 0xA5, 0xA5);
	private static final Color CARD = ColorScheme.DARKER_GRAY_COLOR;
	private static final Color CARD_HOVER = new Color(0x2A, 0x28, 0x22);
	private static final Color EDGE = new Color(0x3A, 0x3A, 0x3A);
	private static final Color TRACK = new Color(0x3D, 0x3D, 0x3D);

	/** Room for text inside a card, beside an icon in one, beside a tick and beside a dot. Never more than there really is. */
	static final int TEXT = 192;
	static final int TEXT_BY_ICON = 152;
	static final int TEXT_BY_TICK = 168;
	static final int TEXT_BY_DOT = 174;

	private Ui()
	{
	}

	static Graphics2D smooth(Graphics g)
	{
		final Graphics2D g2 = (Graphics2D) g.create();
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		return g2;
	}

	static JPanel column()
	{
		final JPanel p = new JPanel();
		p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
		p.setOpaque(false);
		p.setAlignmentX(Component.LEFT_ALIGNMENT);
		return p;
	}

	static Component gap(int height)
	{
		return Box.createVerticalStrut(height);
	}

	static JLabel section(String text)
	{
		final JLabel label = line(text, GOLD);
		label.setFont(FontManager.getRunescapeBoldFont());
		label.setBorder(BorderFactory.createEmptyBorder(12, 1, 5, 0));
		return label;
	}

	/** A rounded card. With an action, all of it can be clicked. */
	static final class Card extends JPanel
	{
		private final Color edge;
		private boolean hover;

		Card(Color edge, @Nullable Runnable onClick)
		{
			this.edge = edge;
			setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
			setOpaque(false);
			setAlignmentX(Component.LEFT_ALIGNMENT);
			setBorder(BorderFactory.createEmptyBorder(9, 10, 9, 10));
			if (onClick != null)
			{
				setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
				setToolTipText("Open on scapepath.com");
				addMouseListener(new MouseAdapter()
				{
					@Override
					public void mouseClicked(MouseEvent e)
					{
						onClick.run();
					}

					@Override
					public void mouseEntered(MouseEvent e)
					{
						hover = true;
						repaint();
					}

					@Override
					public void mouseExited(MouseEvent e)
					{
						hover = false;
						repaint();
					}
				});
			}
		}

		@Override
		public Dimension getMaximumSize()
		{
			return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			final Graphics2D g2 = smooth(g);
			g2.setColor(hover ? CARD_HOVER : CARD);
			g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
			g2.setColor(hover ? GOLD : edge);
			g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
			g2.dispose();
		}
	}

	static Card card(@Nullable Runnable onClick)
	{
		return new Card(EDGE, onClick);
	}

	/** A card that asks for attention. */
	static Card card(Color edge, @Nullable Runnable onClick)
	{
		return new Card(edge, onClick);
	}

	static JLabel line(String text, Color color)
	{
		final JLabel label = new JLabel(text);
		label.setFont(FontManager.getRunescapeFont());
		label.setForeground(color);
		label.setAlignmentX(Component.LEFT_ALIGNMENT);
		return label;
	}

	static JLabel bold(String text, Color color)
	{
		final JLabel label = line(text, color);
		label.setFont(FontManager.getRunescapeBoldFont());
		return label;
	}

	/** Text that wraps to whatever width it is given, and lets clicks through to its card. */
	static JTextArea wrapped(String text, Color color, int width)
	{
		final JTextArea area = new JTextArea(text)
		{
			@Override
			public boolean contains(int x, int y)
			{
				return false;
			}

			/** New text puts the hidden cursor at its end, and that would scroll the whole panel there. */
			@Override
			public void scrollRectToVisible(Rectangle r)
			{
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
		area.setFont(FontManager.getRunescapeFont());
		area.setForeground(color);
		area.setAlignmentX(Component.LEFT_ALIGNMENT);
		// Swing only knows how tall wrapped text is once it knows how wide it is.
		area.setSize(width, Short.MAX_VALUE);
		return area;
	}

	/** One line with something at each end. The left gives way first: a number is never cut short. */
	static JPanel ends(JLabel left, JLabel right)
	{
		final JPanel row = beside(left, null);
		row.add(right, BorderLayout.EAST);
		return row;
	}

	/** An icon with something beside it. */
	static JPanel beside(Component main, @Nullable Component icon)
	{
		final JPanel row = new JPanel(new BorderLayout(8, 0))
		{
			@Override
			public Dimension getMaximumSize()
			{
				return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
			}
		};
		row.setOpaque(false);
		row.setAlignmentX(Component.LEFT_ALIGNMENT);
		row.add(main, BorderLayout.CENTER);
		if (icon != null)
		{
			// Held at the top, however tall the text beside it gets.
			final JPanel top = new JPanel(new BorderLayout());
			top.setOpaque(false);
			top.add(icon, BorderLayout.NORTH);
			row.add(top, BorderLayout.WEST);
		}
		return row;
	}

	/** A framed square that holds an icon. */
	static JPanel tile(Component icon)
	{
		final JPanel tile = new JPanel(new GridBagLayout())
		{
			@Override
			protected void paintComponent(Graphics g)
			{
				final Graphics2D g2 = smooth(g);
				g2.setColor(new Color(0x33, 0x2E, 0x20));
				g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 8, 8);
				g2.setColor(new Color(0x5E, 0x50, 0x28));
				g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 8, 8);
				g2.dispose();
			}
		};
		tile.setOpaque(false);
		tile.setPreferredSize(new Dimension(32, 32));
		tile.add(icon);
		return tile;
	}

	/** A small cup, for races that have no skill icon. */
	static Component cup()
	{
		return painted(18, 18, g ->
		{
			g.setColor(GOLD);
			g.fillArc(4, -4, 10, 16, 180, 180);
			g.fillRect(8, 11, 2, 3);
			g.fillRect(5, 14, 8, 2);
			g.setStroke(new BasicStroke(1.4f));
			g.drawArc(1, 4, 6, 6, 90, 180);
			g.drawArc(11, 4, 6, 6, 270, 180);
		});
	}

	/** A tick once done, an empty ring before that. */
	static Component tick(boolean done)
	{
		return painted(16, 16, g ->
		{
			if (!done)
			{
				g.setColor(MUTED);
				g.setStroke(new BasicStroke(1.4f));
				g.drawOval(1, 1, 13, 13);
				return;
			}
			g.setColor(GOOD);
			g.fillOval(0, 0, 15, 15);
			g.setColor(CARD);
			g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.drawPolyline(new int[]{4, 7, 11}, new int[]{8, 11, 5}, 3);
		});
	}

	static Component dot(Color color)
	{
		return painted(10, 14, g ->
		{
			g.setColor(color);
			g.fillOval(1, 4, 8, 8);
		});
	}

	static Component chevron()
	{
		return painted(8, 14, g ->
		{
			g.setColor(MUTED);
			g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.drawPolyline(new int[]{2, 6, 2}, new int[]{3, 7, 11}, 3);
		});
	}

	private interface Painter
	{
		void paint(Graphics2D g);
	}

	private static Component painted(int width, int height, Painter painter)
	{
		final JPanel p = new JPanel()
		{
			@Override
			protected void paintComponent(Graphics g)
			{
				final Graphics2D g2 = smooth(g);
				painter.paint(g2);
				g2.dispose();
			}
		};
		p.setOpaque(false);
		p.setPreferredSize(new Dimension(width, height));
		p.setMinimumSize(new Dimension(width, height));
		p.setMaximumSize(new Dimension(width, height));
		return p;
	}

	/** How far along something is, from 0 to 1. */
	static final class Bar extends JPanel
	{
		private final Color color;
		private double share;

		Bar(double share, Color color)
		{
			this.color = color;
			setShare(share);
			setOpaque(false);
			setAlignmentX(Component.LEFT_ALIGNMENT);
			setPreferredSize(new Dimension(10, 6));
			setMinimumSize(new Dimension(10, 6));
			setMaximumSize(new Dimension(Integer.MAX_VALUE, 6));
		}

		void setShare(double next)
		{
			share = Double.isNaN(next) ? 0 : Math.max(0, Math.min(1, next));
			repaint();
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			final Graphics2D g2 = smooth(g);
			g2.setColor(TRACK);
			g2.fillRoundRect(0, 0, getWidth(), getHeight(), 6, 6);
			g2.setColor(color);
			final int filled = (int) Math.round(getWidth() * share);
			if (filled > 0)
			{
				g2.fillRoundRect(0, 0, Math.max(6, filled), getHeight(), 6, 6);
			}
			g2.dispose();
		}
	}

	/** The one thing to press: gold. Anything else is a plain button. */
	static JButton primary(String text, Runnable action)
	{
		final JButton b = new JButton(text)
		{
			@Override
			protected void paintComponent(Graphics g)
			{
				final Graphics2D g2 = smooth(g);
				g2.setColor(!isEnabled() ? TRACK : getModel().isRollover() ? GOLD.brighter() : GOLD);
				g2.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
				g2.dispose();
				super.paintComponent(g);
			}
		};
		b.setContentAreaFilled(false);
		b.setBorderPainted(false);
		b.setOpaque(false);
		b.setFont(FontManager.getRunescapeBoldFont());
		b.setForeground(new Color(0x1B, 0x16, 0x08));
		return sized(b, action);
	}

	static JButton plain(String text, Runnable action)
	{
		final JButton b = new JButton(text);
		b.setFont(FontManager.getRunescapeFont());
		return sized(b, action);
	}

	private static JButton sized(JButton b, Runnable action)
	{
		b.setFocusPainted(false);
		b.setAlignmentX(Component.LEFT_ALIGNMENT);
		b.setPreferredSize(new Dimension(b.getPreferredSize().width, 28));
		b.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
		b.addActionListener(e -> action.run());
		return b;
	}

	static String number(long n)
	{
		return String.format(Locale.US, "%,d", n);
	}
}
