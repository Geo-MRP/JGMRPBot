/* SPDX-License-Identifier: AGPL-3.0-or-later */

package com.gmrp.JGMRPBot;

import java.util.*;

import com.gmrp.JGMRPBot.core.databaseManager.exception.DatabaseManagerException;
import com.gmrp.JGMRPBot.core.databaseManager.DatabaseManagerFactory;
import com.gmrp.JGMRPBot.core.databaseManager.DatabaseManager;
import com.gmrp.JGMRPBot.core.gitManager.GitManager;
import com.gmrp.JGMRPBot.core.gitManager.exception.GitManagerException;
import com.gmrp.JGMRPBot.features.moderation.botBait.BotBaitEventController;
import com.gmrp.JGMRPBot.features.aboutCommand.AboutCommandController;
import com.gmrp.JGMRPBot.features.helpCommand.HelpCommandController;
import com.gmrp.JGMRPBot.features.forcesCommand.ForceEmbedView;
import com.gmrp.JGMRPBot.features.forcesCommand.ForceRoleSynchronizer;
import com.gmrp.JGMRPBot.features.forcesCommand.ForcesCommandController;
import com.gmrp.JGMRPBot.features.moderation.botBait.BotBaitView;
import com.gmrp.JGMRPBot.features.aboutCommand.AboutEmbedView;
import com.gmrp.JGMRPBot.features.aboutCommand.VersionReader;
import com.gmrp.JGMRPBot.features.helpCommand.HelpEmbedView;
import com.gmrp.JGMRPBot.features.SlashCommandController;
import com.gmrp.JGMRPBot.features.EventListenerController;
import com.gmrp.JGMRPBot.views.shared.BotEmbedBuilder;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Main {

	private static final Logger LOGGER = LoggerFactory.getLogger(Main.class);

	private GitManager gitManager;
	private DatabaseManager databaseManager;
	private ForceRoleSynchronizer forceRoleSynchronizer;

	private final String version = VersionReader.getVersion();

	private final List<SlashCommandController> slashCommands = new ArrayList<>();
	private final List<EventListenerController> eventListeners = new ArrayList<>();

	static void main(String[] args) {
		new Main().start(args);
	}

	private void start(String[] args) {
		BotConfig.init();
		initGitManager();

		LOGGER.info("Starting JGMRPBot v{} (branch: {})", version, gitManager.getCurrentBranch());

		initDatabaseManager();

		LOGGER.info("Creating JDA instance");
		String myToken = BotConfig.getInstance().getToken();
		JDABuilder builder = JDABuilder.createDefault(myToken);

		addSlashCommands(builder);
		addEventListeners(builder);

		try {
			JDA jda = builder.build().awaitReady();

			BotEmbedBuilder.setAvatarUrl(jda.getSelfUser().getAvatarUrl());

			// Guild to save the commands to
			Guild guild;
			try {
				guild = jda.getGuildById(databaseManager.getConfigKey("SERVER"));
				if (guild == null) {
					throw new RuntimeException("Guild not found");
				}
			} catch (DatabaseManagerException e) {
				throw new RuntimeException("Guild ID not found in the database");
			}

			pushCommandsToGuild(jda, guild);
			forceRoleSynchronizer.synchronizeAll(guild);
		} catch (InterruptedException e) {
			LOGGER.error("JDA instance interrupted", e);
			Thread.currentThread().interrupt();
		}
	}

	private void initGitManager() {
		try {
			gitManager = new GitManager();
			LOGGER.debug("GitManager initialized");
		} catch (GitManagerException e) {
			LOGGER.error("Failed to initialize GitManager", e);
			throw new RuntimeException(e);
		}
	}

	private void initDatabaseManager() {
		try {
			databaseManager = DatabaseManagerFactory.create();
			LOGGER.debug("DatabaseManager initialized");
		} catch (DatabaseManagerException e) {
			LOGGER.error("Failed to initialize DatabaseManager", e);
			throw new RuntimeException(e);
		}
		boolean connectionSucceeded = databaseManager.testConnection();
		if (!connectionSucceeded) {
			LOGGER.error("Failed to connect to the database");
		} else {
			LOGGER.debug("Connected to the database");
		}
		Runtime.getRuntime().addShutdownHook(new Thread(() -> {
			try {
				databaseManager.close();
				LOGGER.info("Database connection closed gracefully");
			} catch (Exception e) {
				LOGGER.error("Failed to close database connection gracefully", e);
			}
		}));
	}

	private void addSlashCommands(JDABuilder builder) {
		AboutEmbedView aboutEmbedView = new AboutEmbedView();
		slashCommands.add(new AboutCommandController(aboutEmbedView, gitManager, databaseManager));

		HelpEmbedView helpEmbedView = new HelpEmbedView();
		slashCommands.add(new HelpCommandController(helpEmbedView));

		ForceEmbedView forceEmbedView = new ForceEmbedView();
		forceRoleSynchronizer = new ForceRoleSynchronizer(databaseManager);
		slashCommands.add(new ForcesCommandController(databaseManager, forceEmbedView, forceRoleSynchronizer));

		for (SlashCommandController controller : slashCommands) {
			builder.addEventListeners(controller); // Tell JDA to listen to them
		}
		LOGGER.debug("Added {} slash commands", slashCommands.size());
	}

	private void addEventListeners(JDABuilder builder) {
		BotBaitView botBaitEmbedView = new BotBaitView();
		eventListeners.add(new BotBaitEventController(botBaitEmbedView, databaseManager));

		for (EventListenerController eventListener : eventListeners) {
			builder.addEventListeners(eventListener);
		}
		LOGGER.debug("Added {} event listeners", eventListeners.size());
	}

	private void pushCommandsToGuild(JDA jda, Guild guild) {
		List<SlashCommandData> commandSetups = new ArrayList<>(slashCommands.size());
		for (SlashCommandController controller : slashCommands) {
			commandSetups.add(controller.getCommandSetup());
		}

		jda.updateCommands().queue(
				globalCommands -> {
					LOGGER.info("Removed {} stale global application commands", globalCommands.size());
					clearGuildCommandsBeforePublish(guild, commandSetups);
				},
				failure -> {
					LOGGER.error("Failed to clear global application commands", failure);
					clearGuildCommandsBeforePublish(guild, commandSetups);
				});
	}

	private void clearGuildCommandsBeforePublish(Guild guild, List<SlashCommandData> commandSetups) {
		guild.updateCommands().queue(
				guildCommands -> {
					LOGGER.info("Removed {} stale guild commands from {}", guildCommands.size(), guild.getName());
					publishCommandsToGuild(guild, commandSetups);
				},
				failure -> {
					LOGGER.error("Failed to clear guild commands from {}", guild.getName(), failure);
					publishCommandsToGuild(guild, commandSetups);
				});
	}

	private void publishCommandsToGuild(Guild guild, List<SlashCommandData> commandSetups) {
		guild.updateCommands().addCommands(commandSetups).queue(
				commands -> LOGGER.info("Published {} current guild commands to {}", commands.size(), guild.getName()),
				failure -> LOGGER.error("Failed to publish current guild commands to {}", guild.getName(), failure));
	}
}
