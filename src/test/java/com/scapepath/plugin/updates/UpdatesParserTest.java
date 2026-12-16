/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.updates;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

/** The contract with the website's {@code buildPluginUpdates}. */
public class UpdatesParserTest
{
	public static final String SAMPLE = "{\"ok\":true,\"version\":1,"
		+ "\"duel\":{\"measure\":\"XP\",\"endsAt\":\"2027-01-11T00:00:00.000Z\",\"settled\":false,"
		+ "\"you\":{\"name\":\"Magic Muck\",\"score\":124500},"
		+ "\"rival\":{\"name\":\"CoreKane\",\"score\":98200,\"combatLevel\":126},\"lead\":26300,\"reward\":null},"
		+ "\"lastDuel\":null,"
		+ "\"competitions\":[{\"id\":\"c1\",\"title\":\"Skill of the Month: Ranged\",\"phase\":\"live\",\"measure\":\"XP\","
		+ "\"skill\":\"Ranged\",\"startsAt\":\"2027-01-01T09:00:00.000Z\",\"endsAt\":\"2027-02-01T09:00:00.000Z\","
		+ "\"prize\":\"5M GP prize pool\",\"firstReward\":5000,\"takingPartReward\":250,"
		+ "\"you\":{\"gained\":84250,\"baseline\":13034431,\"place\":12,\"entrants\":40,\"toNextPlace\":1500,"
		+ "\"clan\":null,\"updatedAt\":\"2027-01-06T06:00:00Z\"},\"enteredAs\":null,\"earned\":null}],"
		+ "\"summary\":\"You have an active duel and 1 competition underway.\","
		+ "\"news\":[{\"id\":\"duel:2027-01-11\",\"text\":\"Your duel\"},{\"id\":\"live:c1\",\"text\":\"Live\"}],"
		+ "\"refreshAfterSeconds\":300}";

	public static PluginUpdates parse(String json)
	{
		return UpdatesParser.parse(new JsonParser().parse(json).getAsJsonObject());
	}

	@Test
	public void readsTheWebsitesAnswer()
	{
		final PluginUpdates u = parse(SAMPLE);
		assertEquals(26_300, u.getDuel().getLead());
		assertEquals(Long.valueOf(126), u.getDuel().getRivalCombatLevel());
		assertNull(u.getLastDuel());
		final PluginUpdates.Competition c = u.getCompetitions().get(0);
		assertEquals(PluginUpdates.Phase.LIVE, c.getPhase());
		assertEquals("5M GP prize pool", c.getPrize());
		assertEquals(Long.valueOf(13_034_431), c.getYou().getBaseline());
		assertEquals(12, c.getYou().getPlace());
		assertNull(c.getYou().getClan());
		assertEquals(2, u.getNews().size());
		assertEquals(300, u.getRefreshAfterSeconds());
	}

	@Test
	public void survivesMissingAndWronglyTypedFields()
	{
		assertNull(UpdatesParser.parse(null));
		assertNull(UpdatesParser.parse(new JsonObject()));
		final PluginUpdates u = parse("{\"duel\":7,\"lastDuel\":{\"you\":{}},\"news\":\"x\",\"competitions\":["
			+ "3,{\"id\":\"a\"},{\"id\":\"b\",\"title\":\"T\",\"phase\":\"unheard-of\"},"
			+ "{\"id\":\"c\",\"title\":\"T\",\"phase\":\"live\",\"endsAt\":\"soon\",\"prize\":{},\"you\":{\"gained\":\"lots\"}}]}");
		assertNull(u.getDuel());
		assertNull(u.getLastDuel());
		assertTrue(u.getNews().isEmpty());
		assertEquals(1, u.getCompetitions().size());
		assertNull(u.getCompetitions().get(0).getEndsAt());
		assertEquals(0, u.getCompetitions().get(0).getYou().getGained());
	}

	@Test
	public void textCannotCarryMarkup()
	{
		final PluginUpdates u = parse("{\"competitions\":[{\"id\":\"c\",\"phase\":\"live\",\"title\":\"<html><b>Hi\\n there\"}]}");
		assertEquals("htmlbHi there", u.getCompetitions().get(0).getTitle());
	}
}
