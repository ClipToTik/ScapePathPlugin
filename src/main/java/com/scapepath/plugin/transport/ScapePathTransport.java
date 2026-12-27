/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.transport;

import com.scapepath.plugin.updates.PluginUpdates;
import javax.annotation.Nullable;

/**
 * The HTTPS transport seam between the plugin and the ScapePath API.
 *
 * <p>Kept as an interface so the {@link com.scapepath.plugin.connection.ConnectionManager}
 * can be unit-tested with a fake, and so the ONE class that touches the network
 * ({@link OkHttpScapePathTransport}) stays small and isolated. Implementations must:
 * use HTTPS only; never log the device token, link code, or payload; apply sane
 * timeouts; and translate HTTP status codes into the typed outcomes below rather than
 * throwing. All methods are blocking and MUST be called off the client/UI thread.</p>
 */
public interface ScapePathTransport
{
	/** Redeem a one-time link code for a device token. */
	LinkOutcome link(String code, @Nullable Long accountHash, @Nullable String rsn,
		@Nullable String accountType);

	/** Upload a serialized snapshot payload, authenticated by the device token. */
	SyncOutcome sync(String deviceToken, String payloadJson);

	/** Report one drop. Best-effort: a drop that does not get through is not retried. */
	void drop(String deviceToken, String dropJson);

	/** Report how the player's Grand Exchange offers stand. Safe to repeat with the same payload. */
	OffersOutcome offers(String deviceToken, String offersJson);

	/** Report the trades the Grand Exchange history tab lists. Replaces the last list. */
	OffersOutcome history(String deviceToken, String historyJson);

	/** Read the duel, competitions and news for one character. Changes nothing on the server. */
	UpdatesOutcome updates(String deviceToken, long accountHash);

	/** Best-effort server-side revoke. Never throws; failures are swallowed. */
	void disconnect(String deviceToken);

	/* --------------------------------- results -------------------------------- */

	/** Outcome of a link attempt. On success {@link #getDeviceToken()} is non-null. */
	final class LinkOutcome
	{
		public enum Kind { SUCCESS, INVALID_CODE, CONFLICT, NETWORK_ERROR, SERVER_ERROR }

		private final Kind kind;
		@Nullable private final String deviceToken;
		@Nullable private final String rsn;

		private LinkOutcome(Kind kind, @Nullable String deviceToken, @Nullable String rsn)
		{
			this.kind = kind;
			this.deviceToken = deviceToken;
			this.rsn = rsn;
		}

		public static LinkOutcome success(String deviceToken, @Nullable String rsn)
		{
			return new LinkOutcome(Kind.SUCCESS, deviceToken, rsn);
		}

		public static LinkOutcome of(Kind kind)
		{
			return new LinkOutcome(kind, null, null);
		}

		public Kind getKind()
		{
			return kind;
		}

		@Nullable
		public String getDeviceToken()
		{
			return deviceToken;
		}

		@Nullable
		public String getRsn()
		{
			return rsn;
		}
	}

	/** Outcome of asking for updates. On success {@link #getUpdates()} is non-null. */
	final class UpdatesOutcome
	{
		public enum Kind { SUCCESS, UNAUTHORIZED, NOT_LINKED, UNAVAILABLE }

		private final Kind kind;
		@Nullable private final PluginUpdates updates;
		private final long retryAfterSeconds;

		private UpdatesOutcome(Kind kind, @Nullable PluginUpdates updates, long retryAfterSeconds)
		{
			this.kind = kind;
			this.updates = updates;
			this.retryAfterSeconds = retryAfterSeconds;
		}

		public static UpdatesOutcome success(PluginUpdates updates)
		{
			return new UpdatesOutcome(Kind.SUCCESS, updates, 0);
		}

		public static UpdatesOutcome of(Kind kind)
		{
			return new UpdatesOutcome(kind, null, 0);
		}

		public static UpdatesOutcome unavailable(long retryAfterSeconds)
		{
			return new UpdatesOutcome(Kind.UNAVAILABLE, null, Math.max(0, retryAfterSeconds));
		}

		public Kind getKind()
		{
			return kind;
		}

		@Nullable
		public PluginUpdates getUpdates()
		{
			return updates;
		}

		public long getRetryAfterSeconds()
		{
			return retryAfterSeconds;
		}
	}

	/** Outcome of reporting Grand Exchange offers or the history tab. */
	final class OffersOutcome
	{
		/** {@code NOT_SYNCED} means the character has to be synced before its offers are taken. */
		public enum Kind { SAVED, PRO_REQUIRED, INVALID, UNAUTHORIZED, NOT_SYNCED, UNAVAILABLE }

		private final Kind kind;
		private final long retryAfterSeconds;

		private OffersOutcome(Kind kind, long retryAfterSeconds)
		{
			this.kind = kind;
			this.retryAfterSeconds = retryAfterSeconds;
		}

		public static OffersOutcome of(Kind kind)
		{
			return new OffersOutcome(kind, 0);
		}

		public static OffersOutcome unavailable(long retryAfterSeconds)
		{
			return new OffersOutcome(Kind.UNAVAILABLE, Math.max(0, retryAfterSeconds));
		}

		public Kind getKind()
		{
			return kind;
		}

		public long getRetryAfterSeconds()
		{
			return retryAfterSeconds;
		}
	}

	/** Outcome of a sync attempt. */
	final class SyncOutcome
	{
		public enum Kind { SUCCESS, RATE_LIMITED, UNAUTHORIZED, INVALID, NETWORK_ERROR, SERVER_ERROR }

		private final Kind kind;
		private final long retryAfterSeconds;

		private SyncOutcome(Kind kind, long retryAfterSeconds)
		{
			this.kind = kind;
			this.retryAfterSeconds = retryAfterSeconds;
		}

		public static SyncOutcome of(Kind kind)
		{
			return new SyncOutcome(kind, 0);
		}

		public static SyncOutcome rateLimited(long retryAfterSeconds)
		{
			return new SyncOutcome(Kind.RATE_LIMITED, Math.max(0, retryAfterSeconds));
		}

		public Kind getKind()
		{
			return kind;
		}

		/** Seconds the server asked us to wait (429 Retry-After); 0 when not provided. */
		public long getRetryAfterSeconds()
		{
			return retryAfterSeconds;
		}
	}
}
