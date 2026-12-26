/* SPDX-License-Identifier: AGPL-3.0-or-later */

package com.gmrp.JGMRPBot;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import com.gmrp.JGMRPBot.core.databaseManager.DatabaseManager;
import com.gmrp.JGMRPBot.core.databaseManager.DatabaseManagerFactory;
import com.gmrp.JGMRPBot.core.databaseManager.exception.DatabaseManagerException;
import com.gmrp.JGMRPBot.features.aboutCommand.AboutCommandController;
import com.gmrp.JGMRPBot.features.forcesCommand.ForcesCommandController;
import com.gmrp.JGMRPBot.features.helpCommand.HelpCommandController;
import com.gmrp.JGMRPBot.features.moderation.botBait.BotBaitEventController;
import com.gmrp.JGMRPBot.views.shared.BotEmbedBuilder;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.SelfUser;
import net.dv8tion.jda.api.interactions.commands.Command;
import net.dv8tion.jda.api.interactions.commands.build.CommandData;
import net.dv8tion.jda.api.requests.restaction.CommandListUpdateAction;

class MainTest {

	private static final String TOKEN = "test-token";
	private static final String SERVER_ID = "123456789012345678";
	private static final String AVATAR_URL = "https://cdn.discordapp.com/avatars/123456789012345678/avatar.png";

	private MockedStatic<BotConfig> botConfigStatic;
	private MockedStatic<DatabaseManagerFactory> databaseManagerFactoryStatic;
	private MockedStatic<JDABuilder> jdaBuilderStatic;
	private MockedStatic<BotEmbedBuilder> botEmbedBuilderStatic;

	private BotConfig botConfig;
	private DatabaseManager databaseManager;
	private JDABuilder jdaBuilder;
	private JDA jda;
	private SelfUser selfUser;
	private Guild guild;
	private CommandListUpdateAction globalCommandAction;
	private CommandListUpdateAction guildCommandAction;
	private CommandListUpdateAction publishCommandAction;

	private final List<Object> registeredListeners = new ArrayList<>();
	private final List<CommandData> publishedCommands = new ArrayList<>();
	private final List<Thread> shutdownHooks = new ArrayList<>();

	@BeforeEach
	void setUp() throws Exception {
		botEmbedBuilderStatic = mockStatic(BotEmbedBuilder.class);
		botConfigStatic = mockStatic(BotConfig.class);
		databaseManagerFactoryStatic = mockStatic(DatabaseManagerFactory.class);
		jdaBuilderStatic = mockStatic(JDABuilder.class);

		botConfig = mock(BotConfig.class);
		when(botConfig.getToken()).thenReturn(TOKEN);
		botConfigStatic.when(BotConfig::getInstance).thenReturn(botConfig);

		databaseManager = mock(DatabaseManager.class);
		when(databaseManager.testConnection()).thenReturn(true);
		when(databaseManager.getConfigKey("SERVER")).thenReturn(SERVER_ID);
		databaseManagerFactoryStatic.when(DatabaseManagerFactory::create).thenReturn(databaseManager);

		selfUser = mock(SelfUser.class);
		when(selfUser.getAvatarUrl()).thenReturn(AVATAR_URL);

		guild = mock(Guild.class);
		when(guild.getName()).thenReturn("Test Guild");

		globalCommandAction = mock(CommandListUpdateAction.class);
		guildCommandAction = mock(CommandListUpdateAction.class);
		publishCommandAction = mock(CommandListUpdateAction.class);
		stubQueueSuccess(globalCommandAction);
		stubQueueSuccess(guildCommandAction);
		stubQueueSuccess(publishCommandAction);

		jda = mock(JDA.class);
		when(jda.awaitReady()).thenReturn(jda);
		when(jda.getSelfUser()).thenReturn(selfUser);
		when(jda.getGuildById(SERVER_ID)).thenReturn(guild);
		when(jda.updateCommands()).thenReturn(globalCommandAction);

		when(guild.updateCommands()).thenReturn(guildCommandAction);
		when(guildCommandAction.addCommands(anyCollection())).thenAnswer(invocation -> {
			Collection<? extends CommandData> commands = invocation.getArgument(0);
			publishedCommands.addAll(commands);
			return publishCommandAction;
		});

		jdaBuilder = mock(JDABuilder.class);
		when(jdaBuilder.addEventListeners(any(Object[].class))).thenAnswer(invocation -> {
			for (Object argument : invocation.getArguments()) {
				if (argument instanceof Object[] listeners) {
					Collections.addAll(registeredListeners, listeners);
				} else {
					registeredListeners.add(argument);
				}
			}
			return jdaBuilder;
		});
		when(jdaBuilder.build()).thenReturn(jda);
		jdaBuilderStatic.when(() -> JDABuilder.createDefault(TOKEN)).thenReturn(jdaBuilder);
	}

	@AfterEach
	void tearDown() {
		botEmbedBuilderStatic.close();
		jdaBuilderStatic.close();
		databaseManagerFactoryStatic.close();
		botConfigStatic.close();
	}

	@Test
	void start_loadsConfigurationAndCreatesJdaWithConfiguredToken() throws Exception {
		startBot();

		botConfigStatic.verify(BotConfig::init);
		databaseManagerFactoryStatic.verify(DatabaseManagerFactory::create);
		verify(databaseManager).testConnection();
		verify(databaseManager).getConfigKey("SERVER");
		verify(botConfig).getToken();
		jdaBuilderStatic.verify(() -> JDABuilder.createDefault(TOKEN));
		verify(jdaBuilder).build();
		verify(jda).awaitReady();
		verify(jda).getSelfUser();
		verify(jda).getGuildById(SERVER_ID);
		botEmbedBuilderStatic.verify(() -> BotEmbedBuilder.setAvatarUrl(AVATAR_URL));
	}

	@Test
	void start_registersAllControllersAndPublishesCommandsToConfiguredGuild() {
		startBot();

		assertEquals(
				List.of(
						AboutCommandController.class,
						HelpCommandController.class,
						ForcesCommandController.class,
						BotBaitEventController.class),
				registeredListeners.stream().map(Object::getClass).toList());

		assertEquals(
				List.of("about", "help", "forces"),
				publishedCommands.stream().map(CommandData::getName).toList());

		verify(jda).updateCommands();
		verify(globalCommandAction).queue(any(), any());
		verify(guild, times(2)).updateCommands();
		verify(guildCommandAction).queue(any(), any());
		verify(guildCommandAction).addCommands(anyCollection());
		verify(publishCommandAction).queue(any(), any());
	}

	@Test
	void start_publishesCommandsWhenClearingStaleCommandsFails() {
		stubQueueFailure(globalCommandAction);
		stubQueueFailure(guildCommandAction);

		startBot();

		assertEquals(
				List.of("about", "help", "forces"),
				publishedCommands.stream().map(CommandData::getName).toList());
		verify(publishCommandAction).queue(any(), any());
	}

	@Test
	void start_continuesWhenDatabaseConnectionTestFails() {
		when(databaseManager.testConnection()).thenReturn(false);

		startBot();

		verify(jdaBuilder).build();
		assertEquals(
				List.of("about", "help", "forces"),
				publishedCommands.stream().map(CommandData::getName).toList());
	}

	@Test
	void start_throwsWhenConfiguredGuildDoesNotExist() {
		when(jda.getGuildById(SERVER_ID)).thenReturn(null);

		RuntimeException exception = assertThrows(RuntimeException.class, this::startBot);

		assertEquals("Guild not found", exception.getMessage());
		verify(jda, never()).updateCommands();
		assertEquals(1, shutdownHooks.size());
		shutdownHooks.getFirst().run();
		verify(databaseManager).close();
	}

	@Test
	void start_throwsWhenServerConfigKeyIsMissing() throws Exception {
		when(databaseManager.getConfigKey("SERVER")).thenThrow(new DatabaseManagerException("missing"));

		RuntimeException exception = assertThrows(RuntimeException.class, this::startBot);

		assertEquals("Guild ID not found in the database", exception.getMessage());
		verify(jda, never()).updateCommands();
	}

	@Test
	void shutdownHook_closesDatabaseManager() {
		startBot();

		assertEquals(1, shutdownHooks.size());
		shutdownHooks.getFirst().run();

		verify(databaseManager).close();
	}

	@Test
	void shutdownHook_doesNotPropagateCloseFailure() {
		doThrow(new RuntimeException("close failed")).when(databaseManager).close();
		startBot();
		Thread shutdownHook = shutdownHooks.getFirst();

		assertDoesNotThrow(shutdownHook::run);
		verify(databaseManager).close();
	}

	@Test
	void start_restoresInterruptFlagWhenJdaIsInterrupted() throws Exception {
		when(jda.awaitReady()).thenThrow(new InterruptedException("interrupted"));

		boolean interrupted;
		try {
			startBot();
			interrupted = Thread.currentThread().isInterrupted();
		} finally {
			Thread.interrupted();
		}

		assertTrue(interrupted);
		verify(jda, never()).getGuildById(anyString());
		verify(jda, never()).updateCommands();
		assertEquals(1, shutdownHooks.size());
		shutdownHooks.getFirst().run();
		verify(databaseManager).close();
	}

	@Test
	void start_doesNotRegisterShutdownHookWhenDatabaseInitializationFails() throws Exception {
		databaseManagerFactoryStatic.when(DatabaseManagerFactory::create)
				.thenThrow(new DatabaseManagerException("db unavailable"));

		RuntimeException exception = assertThrows(RuntimeException.class, this::startBot);

		assertTrue(exception.getCause() instanceof DatabaseManagerException);
		assertTrue(shutdownHooks.isEmpty());
		jdaBuilderStatic.verifyNoInteractions();
	}

	private Main startBot() {
		Main main = new Main(shutdownHooks::add);
		main.start(new String[0]);
		return main;
	}

	private void stubQueueSuccess(CommandListUpdateAction action) {
		doAnswer(invocation -> {
			Consumer<? super List<Command>> success = invocation.getArgument(0);
			success.accept(List.of());
			return null;
		}).when(action).queue(any(), any());
	}

	private void stubQueueFailure(CommandListUpdateAction action) {
		doAnswer(invocation -> {
			Consumer<? super Throwable> failure = invocation.getArgument(1);
			failure.accept(new RuntimeException("Discord request failed"));
			return null;
		}).when(action).queue(any(), any());
	}
}
