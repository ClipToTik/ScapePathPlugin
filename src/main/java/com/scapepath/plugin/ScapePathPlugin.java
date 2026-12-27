/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin;

import com.google.inject.Binder;
import com.google.inject.Provides;
import com.scapepath.plugin.collector.AchievementDiaryCollector;
import com.scapepath.plugin.collector.BankCollector;
import com.scapepath.plugin.collector.CollectionLogCollector;
import com.scapepath.plugin.collector.CombatAchievementCollector;
import com.scapepath.plugin.collector.CollectorRegistry;
import com.scapepath.plugin.collector.EquipmentCollector;
import com.scapepath.plugin.collector.IdentityCollector;
import com.scapepath.plugin.collector.InventoryCollector;
import com.scapepath.plugin.collector.QuestCollector;
import com.scapepath.plugin.collector.SkillsCollector;
import com.scapepath.plugin.collector.WealthCollector;
import com.scapepath.plugin.connection.ConfigTokenStore;
import com.scapepath.plugin.connection.ConnectionManager;
import com.scapepath.plugin.connection.ConnectionState;
import com.scapepath.plugin.connection.TokenStore;
import com.scapepath.plugin.drops.DropReporter;
import com.scapepath.plugin.flips.FlipReporter;
import com.scapepath.plugin.flips.HistoryTab;
import com.scapepath.plugin.game.BankTracker;
import com.scapepath.plugin.game.CollectionLogDefinitions;
import com.scapepath.plugin.game.CombatAchievementDefinitions;
import com.scapepath.plugin.game.DiaryDefinitions;
import com.scapepath.plugin.game.GameStateAccessor;
import com.scapepath.plugin.game.RuneLiteGameStateAccessor;
import com.scapepath.plugin.snapshot.SnapshotService;
import com.scapepath.plugin.transport.GatedScapePathTransport;
import com.scapepath.plugin.transport.ScapePathTransport;
import com.scapepath.plugin.ui.ScapePathPanel;
import com.scapepath.plugin.updates.UpdatesService;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Skill;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.GrandExchangeOfferChanged;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.ScriptPostFired;
import net.runelite.api.events.StatChanged;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.events.WidgetClosed;
import net.runelite.api.events.WidgetLoaded;
import net.runelite.api.events.WorldChanged;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.chat.ChatColorType;
import net.runelite.client.chat.ChatMessageBuilder;
import net.runelite.client.chat.ChatMessageManager;
import net.runelite.client.chat.QueuedMessage;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.ItemStack;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.loottracker.LootReceived;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.util.ImageUtil;
import net.runelite.client.util.LinkBrowser;
import net.runelite.client.util.Text;
import net.runelite.http.api.loottracker.LootRecordType;

/**
 * ScapePath — account progression companion/integration for RuneLite.
 *
 * <p>The plugin reads identity, skills, quests, diaries, combat achievements, inventory,
 * equipment, interface-gated bank, and derived wealth from the live client. It remains
 * passive and read-only — no gameplay automation, no input. The side panel holds the
 * connection controls and the player's ScapePath duel and competitions; the collected state is synchronized to
 * the ScapePath website (the reasoning layer) rather than mirrored in RuneLite. When the
 * user explicitly connects their ScapePath account (entering a one-time code), the
 * normalized snapshot is synced over HTTPS via {@link ConnectionManager}; nothing is
 * transmitted otherwise. Big drops are posted only when the separate "Post big drops"
 * setting is on, and Grand Exchange offers and trade history only when
 * "Track my flips" is.</p>
 *
 * <p>Responsibilities kept here are lifecycle and orchestration only: registering
 * collectors, subscribing to RuneLite events, and driving snapshot rebuilds on the
 * client thread. Reading is delegated to
 * {@link com.scapepath.plugin.game.GameStateAccessor} and the collectors.</p>
 */
@Slf4j
@PluginDescriptor(
	name = "ScapePath",
	description = "Read-only OSRS account progression companion; optionally syncs your own "
		+ "account state, shows your ScapePath duels and competitions, and posts your big drops, over HTTPS after you connect with a one-time code",
	tags = {"account", "progression", "skills", "quests", "diary", "bank", "scapepath"}
)
public class ScapePathPlugin extends Plugin
{
	@Inject
	private Client client;

	@Inject
	private ScapePathConfig config;

	@Inject
	private ConfigManager configManager;

	@Inject
	private ConnectionManager connectionManager;

	@Inject
	private CollectorRegistry collectorRegistry;

	@Inject
	private SnapshotService snapshotService;

	@Inject
	private IdentityCollector identityCollector;

	@Inject
	private SkillsCollector skillsCollector;

	@Inject
	private QuestCollector questCollector;

	@Inject
	private AchievementDiaryCollector achievementDiaryCollector;

	@Inject
	private InventoryCollector inventoryCollector;

	@Inject
	private EquipmentCollector equipmentCollector;

	@Inject
	private BankCollector bankCollector;

	@Inject
	private WealthCollector wealthCollector;

	@Inject
	private CollectionLogCollector collectionLogCollector;

	@Inject
	private CombatAchievementCollector combatAchievementCollector;

	@Inject
	private BankTracker bankTracker;

	@Inject
	private GameStateAccessor game;

	@Inject
	private DropReporter dropReporter;

	@Inject
	private FlipReporter flipReporter;

	@Inject
	private UpdatesService updatesService;

	@Inject
	private ChatMessageManager chatMessageManager;

	@Inject
	private SkillIconManager skillIconManager;

	@Inject
	private ItemManager itemManager;

	@Inject
	private ClientThread clientThread;

	@Inject
	private ClientToolbar clientToolbar;

	/** The first-time steps are over. Not a {@code @ConfigItem}, so it never shows in settings. */
	private static final String KEY_STARTED = "gettingStartedDone";

	/** The website's gold, and a darker one that can be read on the chatbox's own background. */
	private static final Color CHAT_GOLD = new Color(0xE0, 0xB0, 0x32);
	private static final Color CHAT_GOLD_ON_PARCHMENT = new Color(0x7A, 0x4E, 0x00);

	private ScapePathPanel panel;
	private NavigationButton navButton;

	/** Coalesces bursts of events into a single rebuild on the next game tick. */
	private volatile boolean snapshotDirty;

	@Override
	public void configure(Binder binder)
	{
		// Bind the read-only client seam to its live implementation.
		binder.bind(GameStateAccessor.class).to(RuneLiteGameStateAccessor.class);
		// Bind the network transport to the config-gated decorator. It wraps the real
		// OkHttp transport (injected as the concrete class) and blocks every request when
		// scapePathDataSyncEnabled is off — the single, authoritative networking gate.
		binder.bind(ScapePathTransport.class).to(GatedScapePathTransport.class);
		binder.bind(TokenStore.class).to(ConfigTokenStore.class);
	}

	@Override
	protected void startUp()
	{
		log.debug("ScapePath started (build {})", ScapePath.VERSION);

		connectionManager.setStateListener(this::onConnectionStateChanged);
		connectionManager.setSnapshotSupplier(snapshotService::getLatest);

		dropReporter.setSink(connectionManager::sendDrop);

		// Register collectors. Order is irrelevant; each owns one section.
		collectorRegistry.register(identityCollector);
		collectorRegistry.register(skillsCollector);
		collectorRegistry.register(questCollector);
		collectorRegistry.register(achievementDiaryCollector);
		collectorRegistry.register(inventoryCollector);
		collectorRegistry.register(equipmentCollector);
		collectorRegistry.register(bankCollector);
		collectorRegistry.register(wealthCollector);
		collectorRegistry.register(collectionLogCollector);
		collectorRegistry.register(combatAchievementCollector);

		// Side panel: connection controls, then duel and competition standings.
		panel = new ScapePathPanel();
		panel.setConnectionHandlers(
			connectionManager::link,
			connectionManager::syncNow,
			connectionManager::disconnect);
		panel.setHelpers(this::skillIcon, (id, label) -> itemManager.getImage(id).addTo(label), LinkBrowser::browse);
		panel.setGettingStarted(configManager.getConfiguration(ScapePath.CONFIG_GROUP, KEY_STARTED) != null,
			() -> configManager.setConfiguration(ScapePath.CONFIG_GROUP, KEY_STARTED, true));
		updateSettings();
		final ScapePathPanel p = panel;
		snapshotService.setListener(snapshot -> p.update(snapshot, !game.isTemporaryWorld()));
		flipReporter.start(connectionManager::sendOffers, connectionManager::sendHistory, connectionManager::syncNow,
			p::updateFlipsNeedPro, updatesService::onOffersSaved);
		updatesService.start(connectionManager::fetchUpdates, p::updateStandings, this::showInChat);

		navButton = NavigationButton.builder()
			.tooltip("ScapePath")
			.icon(createIcon())
			.priority(7)
			.panel(panel)
			.build();
		clientToolbar.addNavigation(navButton);

		// Restore any prior connection from local storage (no network).
		connectionManager.restore();

		// Build an initial snapshot on the client thread (reflects current login state).
		requestRefresh();
	}

	@Override
	protected void shutDown()
	{
		if (navButton != null)
		{
			clientToolbar.removeNavigation(navButton);
			navButton = null;
		}
		snapshotService.setListener(null);
		updatesService.stop();
		panel = null;

		// Detach listeners only. Do NOT disconnect: stopping the plugin (or closing the
		// client) must not revoke the user's ScapePath link — the token persists so the
		// connection survives restarts.
		connectionManager.setStateListener(null);
		connectionManager.setSnapshotSupplier(null);
		flipReporter.stop();
		dropReporter.setSink(null);
		dropReporter.reset();
		bankTracker.reset();
		snapshotDirty = false;
		log.debug("ScapePath stopped");
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (ScapePath.CONFIG_GROUP.equals(event.getGroup()))
		{
			updateSettings();
		}
	}

	private void updateSettings()
	{
		final ScapePathPanel p = panel;
		if (p != null)
		{
			p.updateSettings(config.syncEnabled(), config.postDrops(), config.trackFlips());
		}
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		if (event.getGameState() == GameState.LOGIN_SCREEN)
		{
			// Logged out: clear the cached bank so one account's bank is never shown for
			// another. It reverts to "never synced" until reopened.
			bankTracker.reset();
			dropReporter.reset();
			flipReporter.onLogout();
		}
		else if (event.getGameState() == GameState.HOPPING)
		{
			flipReporter.onHop();
		}
		else if (event.getGameState() == GameState.LOGGING_IN)
		{
			flipReporter.onLogin();
		}

		// Login (and other transitions) invalidate the snapshot.
		if (event.getGameState() == GameState.LOGGED_IN
			|| event.getGameState() == GameState.LOGIN_SCREEN)
		{
			snapshotDirty = true;
		}
	}

	@Subscribe
	public void onItemContainerChanged(ItemContainerChanged event)
	{
		final int id = event.getContainerId();
		if (id == InventoryID.BANK)
		{
			// A fresh, authoritative read of the bank (bank is open). Cache it with a
			// timestamp; freshness is decided by the BankCollector from the open flag.
			bankTracker.updateItems(game.readContainer(InventoryID.BANK), Instant.now());
			snapshotDirty = true;
		}
		else if (id == InventoryID.INV || id == InventoryID.WORN)
		{
			snapshotDirty = true;
		}
	}

	@Subscribe
	public void onWidgetLoaded(WidgetLoaded event)
	{
		if (event.getGroupId() == InterfaceID.BANKMAIN)
		{
			bankTracker.setOpen(true);
			snapshotDirty = true;
		}
	}

	@Subscribe
	public void onWidgetClosed(WidgetClosed event)
	{
		if (event.getGroupId() == InterfaceID.BANKMAIN)
		{
			// Bank closed: retain the cached contents but mark them stale.
			bankTracker.setOpen(false);
			snapshotDirty = true;
		}
	}

	@Subscribe
	public void onLootReceived(LootReceived event)
	{
		final Map<Integer, Integer> items = new LinkedHashMap<>();
		for (ItemStack i : event.getItems())
		{
			items.merge(game.canonicalItemId(i.getId()), i.getQuantity(), Integer::sum);
		}
		dropReporter.onLoot(event.getName(), event.getType() == LootRecordType.PLAYER, items);
	}

	@Subscribe
	public void onGrandExchangeOfferChanged(GrandExchangeOfferChanged event)
	{
		flipReporter.onOffer(event.getSlot(), event.getOffer());
	}

	@Subscribe
	public void onScriptPostFired(ScriptPostFired event)
	{
		if (event.getScriptId() == HistoryTab.FILLED_SCRIPT)
		{
			flipReporter.onHistoryTab();
		}
	}

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		// The game's own messages only: what other players say is never read.
		if (event.getType() == ChatMessageType.GAMEMESSAGE || event.getType() == ChatMessageType.SPAM)
		{
			dropReporter.onGameMessage(Text.removeTags(event.getMessage()));
		}
	}

	@Subscribe
	public void onStatChanged(StatChanged event)
	{
		// A skill changed; mark dirty and let onGameTick coalesce the rebuild.
		snapshotDirty = true;
	}

	@Subscribe
	public void onWorldChanged(WorldChanged event)
	{
		snapshotDirty = true;
	}

	@Subscribe
	public void onVarbitChanged(VarbitChanged event)
	{
		// Targeted, not blanket: only rebuild for quest-point (quest completion) or
		// achievement-diary varbit changes, so we don't rebuild on every unrelated varbit.
		if (event.getVarpId() == VarPlayerID.QP
			|| CollectionLogDefinitions.varpIds().contains(event.getVarpId())
			|| DiaryDefinitions.varbitIds().contains(event.getVarbitId())
			|| CombatAchievementDefinitions.varbitIds().contains(event.getVarbitId()))
		{
			snapshotDirty = true;
		}
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		// Before any rebuild, so one character's standings are never shown with another's XP.
		if (game.isLoggedIn())
		{
			updatesService.onTick(game.getAccountHash());
		}

		flipReporter.onTick();

		// Event handlers run on the client thread, so reading here is safe. This
		// coalesces bursts (e.g. the ~23 StatChanged events fired at login) into one
		// rebuild per tick at most, avoiding any aggressive polling loop.
		if (snapshotDirty)
		{
			snapshotDirty = false;
			snapshotService.rebuild();
			// After a rebuild, offer the fresh snapshot to the sync layer. This is
			// throttled + opt-in inside the manager; it dispatches network work
			// off-thread and never blocks this client tick.
			connectionManager.maybeAutoSync(config.syncEnabled());
		}
	}

	/** Schedule a snapshot rebuild on the client thread (used for the initial snapshot). */
	private void requestRefresh()
	{
		clientThread.invoke(snapshotService::rebuild);
	}

	/** One line in the chatbox that only this player sees. Gold, because red reads as a warning. */
	private void showInChat(String message)
	{
		final boolean dark = client.isResized() && client.getVarbitValue(VarbitID.CHATBOX_TRANSPARENCY) == 1;
		chatMessageManager.queue(QueuedMessage.builder()
			.type(ChatMessageType.CONSOLE)
			.runeLiteFormattedMessage(new ChatMessageBuilder()
				.append(dark ? CHAT_GOLD : CHAT_GOLD_ON_PARCHMENT, "ScapePath: ")
				.append(ChatColorType.NORMAL)
				.append(message)
				.build())
			.build());
	}

	private BufferedImage skillIcon(String name)
	{
		for (Skill skill : Skill.values())
		{
			if (skill.getName().equalsIgnoreCase(name))
			{
				return skillIconManager.getSkillImage(skill, true);
			}
		}
		return null;
	}

	/** Reflect connection state into the read-only config status + the side panel. */
	private void onConnectionStateChanged(ConnectionState state)
	{
		configManager.setConfiguration(ScapePath.CONFIG_GROUP, "connectionStatus", state.getDisplayText());
		if (!connectionManager.isConnected())
		{
			// The next link could be another ScapePath account.
			flipReporter.reset();
		}
		updatesService.onConnection(connectionManager.isConnected(), connectionManager.getLastSyncAt());
		final ScapePathPanel p = panel;
		if (p != null)
		{
			p.updateConnection(state, connectionManager.isConnected(),
				connectionManager.getLastSyncAt(), connectionManager.getLastError());
		}
	}

	private static BufferedImage createIcon()
	{
		// The ScapePath website's logo (same artwork as the Plugin Hub listing icon.png),
		// packaged as a classpath resource. RuneLite scales it to the
		// sidebar navigation size.
		return ImageUtil.loadImageResource(ScapePathPlugin.class, "/com/scapepath/plugin/icon.png");
	}

	@Provides
	ScapePathConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(ScapePathConfig.class);
	}
}
