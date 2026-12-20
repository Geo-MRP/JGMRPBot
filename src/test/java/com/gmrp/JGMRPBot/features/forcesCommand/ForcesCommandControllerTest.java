/* SPDX-License-Identifier: AGPL-3.0-or-later */

package com.gmrp.JGMRPBot.features.forcesCommand;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;

class ForcesCommandControllerTest {

	@Test
	void commandSetup_shouldRegisterExpectedForceManagementGroups() {
		ForcesCommandController controller = new ForcesCommandController(null, new ForceEmbedView(), null);
		SlashCommandData command = controller.getCommandSetup();

		assertEquals("forces", command.getName());
		assertEquals(3, command.getSubcommands().size());
		assertEquals(1, command.getSubcommandGroups().size());
		assertEquals(11, command.getSubcommandGroups().getFirst().getSubcommands().size());
	}
}
