/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.updates;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nullable;

/**
 * Reads the website's answer. Anything missing or the wrong type is left out rather than
 * thrown, so a website change can never break the client. Text has markup characters
 * removed, because it is drawn in the chatbox and in Swing labels.
 */
public final class UpdatesParser
{
	private static final int MAX_ITEMS = 50;
	private static final int MAX_TEXT = 200;

	private UpdatesParser()
	{
	}

	/** Null when this isn't an updates answer at all. */
	@Nullable
	public static PluginUpdates parse(@Nullable JsonObject json)
	{
		if (json == null || !json.has("competitions"))
		{
			return null;
		}
		final List<PluginUpdates.Competition> competitions = new ArrayList<>();
		for (JsonObject c : objects(json, "competitions"))
		{
			final PluginUpdates.Competition parsed = competition(c);
			if (parsed != null)
			{
				competitions.add(parsed);
			}
		}
		final Long refresh = number(json, "refreshAfterSeconds");
		return new PluginUpdates(
			duel(object(json, "duel")),
			duel(object(json, "lastDuel")),
			Collections.unmodifiableList(competitions),
			text(json, "summary"),
			news(json),
			flips(object(json, "flips")),
			refresh == null ? PluginUpdates.EMPTY.getRefreshAfterSeconds() : refresh);
	}

	private static List<PluginUpdates.News> news(JsonObject o)
	{
		final List<PluginUpdates.News> news = new ArrayList<>();
		for (JsonObject n : objects(o, "news"))
		{
			final String id = text(n, "id");
			final String text = text(n, "text");
			if (id != null && text != null)
			{
				news.add(new PluginUpdates.News(id, text));
			}
		}
		return Collections.unmodifiableList(news);
	}

	@Nullable
	private static PluginUpdates.Flips flips(@Nullable JsonObject f)
	{
		if (f == null)
		{
			return null;
		}
		final List<PluginUpdates.Holding> holding = new ArrayList<>();
		for (JsonObject h : objects(f, "holding"))
		{
			final Long item = number(h, "itemId");
			final Long quantity = number(h, "quantity");
			final Double paid = decimal(h, "paid");
			if (item != null && quantity != null && paid != null)
			{
				holding.add(new PluginUpdates.Holding(item.intValue(), or(text(h, "name"), "Item"), quantity,
					new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.US)).format(paid),
					number(h, "sellAt"), number(h, "breakEven"), number(h, "profit")));
			}
		}
		final List<PluginUpdates.Offer> offers = new ArrayList<>();
		for (JsonObject o : objects(f, "offers"))
		{
			final Long item = number(o, "itemId");
			final Long price = number(o, "price");
			final Long total = number(o, "total");
			if (item != null && price != null && total != null)
			{
				offers.add(new PluginUpdates.Offer(item.intValue(), or(text(o, "name"), "Item"), "buy".equals(text(o, "side")),
					price, total, or(number(o, "quantity"), 0L), tone(text(o, "tone")), text(o, "note")));
			}
		}
		return new PluginUpdates.Flips(Collections.unmodifiableList(holding), Collections.unmodifiableList(offers), news(f));
	}

	private static PluginUpdates.Offer.Tone tone(@Nullable String s)
	{
		return "good".equals(s) ? PluginUpdates.Offer.Tone.GOOD
			: "bad".equals(s) ? PluginUpdates.Offer.Tone.BAD : PluginUpdates.Offer.Tone.PLAIN;
	}

	@Nullable
	private static PluginUpdates.Duel duel(@Nullable JsonObject d)
	{
		final JsonObject you = d == null ? null : object(d, "you");
		final JsonObject rival = d == null ? null : object(d, "rival");
		if (you == null || rival == null)
		{
			return null;
		}
		return new PluginUpdates.Duel(
			or(text(d, "measure"), "XP"),
			time(d, "endsAt"),
			or(text(you, "name"), "You"),
			or(number(you, "score"), 0L),
			or(text(rival, "name"), "Rival"),
			or(number(rival, "score"), 0L),
			number(rival, "combatLevel"),
			number(d, "reward"));
	}

	@Nullable
	private static PluginUpdates.Competition competition(JsonObject c)
	{
		final String id = text(c, "id");
		final String title = text(c, "title");
		final PluginUpdates.Phase phase = phase(text(c, "phase"));
		if (id == null || title == null || phase == null)
		{
			return null;
		}
		final JsonObject you = object(c, "you");
		return new PluginUpdates.Competition(
			id,
			title,
			phase,
			or(text(c, "measure"), "XP"),
			text(c, "skill"),
			time(c, "startsAt"),
			time(c, "endsAt"),
			text(c, "prize"),
			number(c, "firstReward"),
			you == null ? null : new PluginUpdates.Entry(
				or(number(you, "gained"), 0L),
				number(you, "baseline"),
				or(number(you, "place"), 0L),
				or(number(you, "entrants"), 0L),
				number(you, "toNextPlace"),
				text(you, "clan")),
			text(c, "enteredAs"),
			number(c, "earned"));
	}

	@Nullable
	private static PluginUpdates.Phase phase(@Nullable String s)
	{
		for (PluginUpdates.Phase p : PluginUpdates.Phase.values())
		{
			if (p.name().equalsIgnoreCase(s))
			{
				return p;
			}
		}
		return null;
	}

	private static List<JsonObject> objects(JsonObject o, String key)
	{
		final JsonElement e = o.get(key);
		if (e == null || !e.isJsonArray())
		{
			return Collections.emptyList();
		}
		final JsonArray array = e.getAsJsonArray();
		final List<JsonObject> out = new ArrayList<>();
		for (int i = 0; i < array.size() && i < MAX_ITEMS; i++)
		{
			if (array.get(i).isJsonObject())
			{
				out.add(array.get(i).getAsJsonObject());
			}
		}
		return out;
	}

	@Nullable
	private static JsonObject object(JsonObject o, String key)
	{
		final JsonElement e = o.get(key);
		return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
	}

	@Nullable
	private static String text(JsonObject o, String key)
	{
		final JsonElement e = o.get(key);
		if (e == null || !e.isJsonPrimitive())
		{
			return null;
		}
		final String s = e.getAsString().replaceAll("[<>]", "").replaceAll("\\s+", " ").trim();
		return s.isEmpty() ? null : s.substring(0, Math.min(s.length(), MAX_TEXT));
	}

	@Nullable
	private static Long number(JsonObject o, String key)
	{
		final Double d = decimal(o, key);
		return d == null ? null : (long) (double) d;
	}

	@Nullable
	private static Double decimal(JsonObject o, String key)
	{
		final JsonElement e = o.get(key);
		if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber())
		{
			return null;
		}
		return e.getAsDouble();
	}

	@Nullable
	private static Instant time(JsonObject o, String key)
	{
		final String s = text(o, key);
		try
		{
			return s == null ? null : Instant.parse(s);
		}
		catch (DateTimeParseException e)
		{
			return null;
		}
	}

	private static <T> T or(@Nullable T value, T fallback)
	{
		return value == null ? fallback : value;
	}
}
