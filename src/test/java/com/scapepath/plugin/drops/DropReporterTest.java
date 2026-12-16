/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.drops;

import com.scapepath.plugin.game.FakeGameStateAccessor;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class DropReporterTest
{
	private static final int TASSETS = 11834;

	private final FakeGameStateAccessor game =
		new FakeGameStateAccessor().loggedIn("Zezima", 301, 0, 42L).price(TASSETS, 12_000_000).price(536, 2_000);
	private final List<String> sent = new ArrayList<>();
	private Instant now = Instant.parse("2026-12-15T12:00:00Z");
	private boolean on = true;

	private DropReporter reporter()
	{
		final DropReporter r = new DropReporter(game, () -> on, () -> now);
		r.setSink(sent::add);
		return r;
	}

	@Test
	public void sendsABigDropWithItsKillCount()
	{
		final DropReporter r = reporter();
		r.onGameMessage("Your General Graardor kill count is: 1,204.");
		r.onLoot("General Graardor", false, Collections.singletonMap(TASSETS, 1));
		assertEquals(Collections.singletonList("{\"schemaVersion\":1,\"accountHash\":\"42\",\"kind\":\"loot\","
			+ "\"source\":\"General Graardor\",\"killCount\":1204,\"items\":[{\"id\":11834,\"quantity\":1}]}"), sent);
	}

	@Test
	public void aKillCountFromAnotherBossOrLongAgoIsNotUsed()
	{
		final DropReporter r = reporter();
		r.onGameMessage("Your Zulrah kill count is: 5.");
		r.onLoot("General Graardor", false, Collections.singletonMap(TASSETS, 1));
		now = now.plusSeconds(31);
		r.onLoot("Zulrah", false, Collections.singletonMap(TASSETS, 1));
		assertEquals(2, sent.size());
		assertFalse(String.join("", sent).contains("killCount"));
	}

	@Test
	public void smallDropsStayPrivate()
	{
		reporter().onLoot("Blue dragon", false, Collections.singletonMap(536, 2));
		assertTrue(sent.isEmpty());
	}

	@Test
	public void nothingIsSentWhenOffLoggedOutOrOnATemporaryWorld()
	{
		on = false;
		reporter().onLoot("General Graardor", false, Collections.singletonMap(TASSETS, 1));
		reporter().onGameMessage("You have a funny feeling like you're being followed.");
		on = true;
		game.temporaryWorld(true);
		reporter().onLoot("General Graardor", false, Collections.singletonMap(TASSETS, 1));
		game.temporaryWorld(false).loggedOut();
		reporter().onLoot("General Graardor", false, Collections.singletonMap(TASSETS, 1));
		assertTrue(sent.isEmpty());
	}

	@Test
	public void aPvpKillNeverNamesTheOtherPlayer()
	{
		reporter().onLoot("Some Player", true, Collections.singletonMap(TASSETS, 1));
		assertEquals(1, sent.size());
		assertFalse(sent.get(0).contains("Some Player"));
	}

	@Test
	public void petsAndLogSlots()
	{
		final DropReporter r = reporter();
		r.onGameMessage("You have a funny feeling like you're being followed.");
		r.onGameMessage("New item added to your collection log: Pet snakeling");
		r.onGameMessage("You have a funny feeling like you would have been followed...");
		assertEquals(2, sent.size());
		assertTrue(sent.get(0).contains("\"kind\":\"pet\""));
		assertTrue(sent.get(1).contains("\"itemName\":\"Pet snakeling\""));
	}

	@Test
	public void readsTheGamesKillCountMessages()
	{
		assertEquals("Vorkath", DropMessages.killCount("Your Vorkath kill count is: 87.").source);
		final DropMessages.KillCount raid = DropMessages.killCount("Your completed Chambers of Xeric count is: 12.");
		assertEquals("Chambers of Xeric", raid.source);
		assertEquals(12, raid.count);
		assertEquals("Barrows", DropMessages.killCount("Your Barrows chest count is: 300.").source);
		assertNull(DropMessages.killCount("Your reward is: 1 x Coal."));
	}
}
