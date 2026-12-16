/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.updates;

import javax.annotation.Nullable;
import lombok.Value;

/** What the panel can currently say about the player's standings. */
@Value
public class UpdatesView
{
	public enum Status
	{
		/** Nobody has logged in yet. */
		WAITING_FOR_LOGIN,
		LOADING,
		READY,
		/** Account data sync is switched off, so nothing may be asked. */
		SYNC_OFF,
		/** The character logged in isn't linked to this ScapePath account. */
		NOT_LINKED,
		/** ScapePath couldn't answer; asked again shortly. */
		UNAVAILABLE
	}

	Status status;
	/** Present only when {@link Status#READY}. */
	@Nullable PluginUpdates updates;

	public static UpdatesView of(Status status)
	{
		return new UpdatesView(status, null);
	}
}
