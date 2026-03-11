package com.doomnotifier;

import com.google.inject.Provides;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.NPC;
import net.runelite.api.Projectile;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ProjectileMoved;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.overlay.OverlayManager;

import java.util.HashSet;
import java.util.Set;

@Slf4j
@PluginDescriptor(
	name = "Doom Rock Notifier",
	description = "Flashes a screen overlay when the Doom of Mokhaiotl launches its rock projectile",
	tags = {"doom", "mokhaiotl", "boss", "notifier", "pvm", "overlay", "flash", "varlamore"}
)
public class DoomRockNotifierPlugin extends Plugin
{
	/**
	 * NPC ID for the Doom of Mokhaiotl.
	 * The boss uses multiple IDs across delve phases — all are included.
	 * Verify / update these via the RuneLite NPC Indicator or cache tool.
	 */
	static final int[] DOOM_NPC_IDS = {
		13191, 13192, 13193, 13194, 13195, 13196, 13197, 13198
	};

	/**
	 * Projectile / spotanim IDs for the boulder throw attack.
	 * - Normal brown rock  → ranged follow-up
	 * - Glowing blue rock  → magic follow-up
	 * Both disable protection prayers on explosion, which is the dangerous moment.
	 *
	 * These IDs were sourced from community cache-dump threads and the OSRS Wiki.
	 * If the values are wrong in your build, open the RuneLite "Projectile ID" debug
	 * overlay (Settings → Developer → Show projectile IDs) and note the IDs while
	 * fighting Doom, then replace the constants below.
	 */
	static final int DOOM_ROCK_PROJECTILE_NORMAL = 2901;  // brown / ranged-first rock
	static final int DOOM_ROCK_PROJECTILE_MAGIC  = 2902;  // glowing blue / magic-first rock

	// How many game ticks to keep the flash visible after detection (1 tick ≈ 0.6 s)
	static final int FLASH_DURATION_TICKS = 3;

	@Inject
	private Client client;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private DoomRockNotifierOverlay overlay;

	@Inject
	private DoomRockNotifierConfig config;

	/** Tracks projectile IDs we have already fired a flash for this tick. */
	private final Set<Integer> seenProjectileIds = new HashSet<>();

	/** Ticks remaining for the current flash. 0 = not flashing. */
	private int flashTicksRemaining = 0;

	/** Whether the most recently detected rock is the blue (magic) variant. */
	private boolean lastRockWasMagic = false;

	@Provides
	DoomRockNotifierConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(DoomRockNotifierConfig.class);
	}

	@Override
	protected void startUp()
	{
		overlayManager.add(overlay);
		log.debug("Doom Rock Notifier started");
	}

	@Override
	protected void shutDown()
	{
		overlayManager.remove(overlay);
		flashTicksRemaining = 0;
		seenProjectileIds.clear();
		log.debug("Doom Rock Notifier stopped");
	}

	// -----------------------------------------------------------------------
	// Event subscriptions
	// -----------------------------------------------------------------------

	/**
	 * ProjectileMoved fires once per projectile per game tick while a projectile
	 * is active.  We only want to trigger on the *first* appearance, which we
	 * track with seenProjectileIds (cleared each tick in onGameTick).
	 */
	@Subscribe
	public void onProjectileMoved(ProjectileMoved event)
	{
		if (client.getGameState() != GameState.LOGGED_IN)
		{
			return;
		}

		Projectile projectile = event.getProjectile();
		int id = projectile.getId();

		// Only react to Doom's rock projectiles
		if (id != DOOM_ROCK_PROJECTILE_NORMAL && id != DOOM_ROCK_PROJECTILE_MAGIC)
		{
			return;
		}

		// Guard: ignore if we already handled this projectile this tick
		// We use a combination of id + start cycle to distinguish instances
		int uniqueKey = id * 1_000_000 + projectile.getStartCycle();
		if (seenProjectileIds.contains(uniqueKey))
		{
			return;
		}

		// Optional: only flash if we are actually inside the Doom arena
		// (i.e. one of the Doom NPCs is visible on screen)
		if (!isDoomPresent())
		{
			return;
		}

		seenProjectileIds.add(uniqueKey);
		lastRockWasMagic = (id == DOOM_ROCK_PROJECTILE_MAGIC);
		flashTicksRemaining = FLASH_DURATION_TICKS;

		log.debug("Doom rock projectile detected! id={} magic={}", id, lastRockWasMagic);
	}

	/** Decrements the flash counter each tick so the overlay fades away. */
	@Subscribe
	public void onGameTick(GameTick event)
	{
		// Clear per-tick dedup set
		seenProjectileIds.clear();

		if (flashTicksRemaining > 0)
		{
			flashTicksRemaining--;
		}
	}

	// -----------------------------------------------------------------------
	// Package-private helpers used by the overlay
	// -----------------------------------------------------------------------

	boolean isFlashing()
	{
		return flashTicksRemaining > 0;
	}

	boolean isLastRockMagic()
	{
		return lastRockWasMagic;
	}

	int getFlashTicksRemaining()
	{
		return flashTicksRemaining;
	}

	// -----------------------------------------------------------------------
	// Internal helpers
	// -----------------------------------------------------------------------

	/**
	 * Returns true if at least one NPC with a Doom ID is currently visible.
	 * This prevents spurious flashes if, by some coincidence, these projectile
	 * IDs appear outside the boss room.
	 */
	private boolean isDoomPresent()
	{
		if (client.getNpcs() == null)
		{
			return false;
		}
		for (NPC npc : client.getNpcs())
		{
			if (npc == null)
			{
				continue;
			}
			int npcId = npc.getId();
			for (int doomId : DOOM_NPC_IDS)
			{
				if (npcId == doomId)
				{
					return true;
				}
			}
		}
		return false;
	}
}
