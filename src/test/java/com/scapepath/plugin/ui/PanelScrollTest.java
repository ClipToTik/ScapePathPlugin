/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.ui;

import com.scapepath.plugin.connection.ConnectionState;
import com.scapepath.plugin.updates.PluginUpdates;
import com.scapepath.plugin.updates.UpdatesParserTest;
import com.scapepath.plugin.updates.UpdatesView;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.time.Instant;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import org.junit.After;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

/** The panel must stay where the player scrolled it, whatever is redrawn. Needs a real window, off screen. */
public class PanelScrollTest
{
	private final PluginUpdates standings = UpdatesParserTest.parse(UpdatesParserTest.SAMPLE);
	private final PluginUpdates withFlips = UpdatesParserTest.parse(UpdatesParserTest.FLIPS);
	private ScapePathPanel panel;
	private JFrame frame;
	private JScrollPane scroll;

	@Before
	public void open() throws Exception
	{
		Assume.assumeFalse(GraphicsEnvironment.isHeadless());
		SwingUtilities.invokeAndWait(() ->
		{
			panel = new ScapePathPanel();
			panel.setGettingStarted(false, () -> { });
			scroll = (JScrollPane) panel.getWrappedPanel().getComponent(0);
			frame = new JFrame();
			frame.setFocusableWindowState(false);
			frame.setType(java.awt.Window.Type.UTILITY);
			frame.setUndecorated(true);
			frame.add(panel.getWrappedPanel());
			frame.setBounds(-5000, 0, 242, 300);
			frame.setVisible(true);
		});
		panel.updateSettings(true, false, true);
		panel.updateConnection(ConnectionState.CONNECTED, true, Instant.now(), null);
		show(standings);
		settle();
	}

	@After
	public void close() throws Exception
	{
		if (frame != null)
		{
			SwingUtilities.invokeAndWait(frame::dispose);
		}
	}

	@Test
	public void redrawingDoesNotScroll() throws Exception
	{
		for (int y : new int[]{0, 200, 450})
		{
			scrollTo(y);
			SwingUtilities.invokeAndWait(panel::refreshTimes);
			settle();
			assertEquals("the clock", y, y());
			panel.updateConnection(ConnectionState.SYNCING, true, Instant.now(), null);
			settle();
			panel.updateConnection(ConnectionState.CONNECTED, true, Instant.now(), null);
			settle();
			assertEquals("a sync", y, y());
			show(standings);
			settle();
			assertEquals("the same standings again", y, y());
		}
	}

	@Test
	public void aLongSessionNeverScrolls() throws Exception
	{
		final java.util.Random random = new java.util.Random(1);
		scrollTo(450);
		final Component read = child(StandingsView.class);
		final int before = onScreen(read);
		for (int i = 0; i < 150; i++)
		{
			switch (random.nextInt(6))
			{
				case 0:
					SwingUtilities.invokeAndWait(panel::refreshTimes);
					break;
				case 1:
					panel.updateConnection(ConnectionState.SYNCING, true, Instant.now(), null);
					break;
				case 2:
					panel.updateConnection(ConnectionState.OFFLINE, true, Instant.now(), "ScapePath sync failed. Will retry.");
					break;
				case 3:
					panel.updateFlipsNeedPro(random.nextBoolean());
					break;
				case 4:
					panel.updateSettings(true, random.nextBoolean(), random.nextBoolean());
					break;
				default:
					panel.updateConnection(ConnectionState.CONNECTED, true, Instant.now(), null);
					break;
			}
			settle();
			assertEquals("after change " + i, before, onScreen(read));
		}
	}

	@Test
	public void somethingNewHigherUpDoesNotMoveWhatIsBeingRead() throws Exception
	{
		final Component read = child(StandingsView.class);
		scrollTo(SwingUtilities.convertPoint(read, new Point(0, 40), scroll.getViewport().getView()).y);
		final int before = onScreen(read);
		show(withFlips);
		settle();
		assertTrue("the flips are above it", child(FlipsView.class).getHeight() > 0);
		assertEquals(before, onScreen(read));
		show(standings);
		settle();
		assertEquals(before, onScreen(read));
	}

	@Test
	public void atTheTopItStaysAtTheTop() throws Exception
	{
		scrollTo(0);
		show(withFlips);
		settle();
		assertEquals(0, y());
	}

	@Test
	public void theClockKeepsTheCards() throws Exception
	{
		// Replacing a card under the mouse loses its highlight, and a click that has begun.
		final Component card = child(StandingsView.class).getComponent(1);
		SwingUtilities.invokeAndWait(panel::refreshTimes);
		show(standings);
		settle();
		assertSame(card, child(StandingsView.class).getComponent(1));
	}

	private void show(PluginUpdates updates)
	{
		panel.updateStandings(new UpdatesView(UpdatesView.Status.READY, updates));
	}

	private int onScreen(Component c)
	{
		return SwingUtilities.convertPoint(c, new Point(0, 0), scroll.getViewport()).y;
	}

	private int y()
	{
		return scroll.getViewport().getViewPosition().y;
	}

	private void scrollTo(int y) throws Exception
	{
		SwingUtilities.invokeAndWait(() -> scroll.getViewport().setViewPosition(new Point(0, y)));
		settle();
		assertEquals("the panel is long enough to scroll here", y, y());
	}

	private Container child(Class<?> type)
	{
		final Container c = find(panel, type);
		assertNotNull(c);
		return c;
	}

	private static Container find(Container in, Class<?> type)
	{
		for (Component c : in.getComponents())
		{
			final Container found = type.isInstance(c) ? (Container) c : c instanceof Container ? find((Container) c, type) : null;
			if (found != null)
			{
				return found;
			}
		}
		return null;
	}

	/** Redraws, and whatever they set off, are queued behind each other. */
	private static void settle() throws Exception
	{
		for (int i = 0; i < 5; i++)
		{
			SwingUtilities.invokeAndWait(() -> { });
		}
	}
}
