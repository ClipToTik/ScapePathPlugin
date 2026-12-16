/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.drops;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nullable;

/** Reads the few game messages a drop needs. Pure text in, values out. */
public final class DropMessages
{
	private static final Pattern KILL_COUNT = Pattern.compile(
		"^Your (?:completed |subdued )?(.+?) (?:kill |harvest |lap |completion |chest |success )?count is:? ?([\\d,]+)");
	private static final Pattern COLLECTION_LOG =
		Pattern.compile("^New item added to your collection log: (.+?)\\.?$");
	private static final Pattern PET = Pattern.compile(
		"^You (?:have a funny feeling like you're being followed"
			+ "|feel something weird sneaking into your backpack)");

	/** A boss and how many times the player has now killed it. */
	public static final class KillCount
	{
		final String source;
		final int count;

		KillCount(String source, int count)
		{
			this.source = source;
			this.count = count;
		}
	}

	private DropMessages()
	{
	}

	@Nullable
	public static KillCount killCount(String message)
	{
		final Matcher m = KILL_COUNT.matcher(message);
		if (!m.find())
		{
			return null;
		}
		try
		{
			return new KillCount(m.group(1), Integer.parseInt(m.group(2).replace(",", "")));
		}
		catch (NumberFormatException e)
		{
			return null;
		}
	}

	/** The item a new collection log slot was filled with, or null. */
	@Nullable
	public static String collectionItem(String message)
	{
		final Matcher m = COLLECTION_LOG.matcher(message);
		return m.find() ? m.group(1) : null;
	}

	/** A pet the player didn't have. "You would have been followed" is a duplicate: not one. */
	public static boolean isNewPet(String message)
	{
		return PET.matcher(message).find();
	}
}
