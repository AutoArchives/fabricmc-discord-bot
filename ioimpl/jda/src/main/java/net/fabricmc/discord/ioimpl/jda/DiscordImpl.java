/*
 * Copyright (c) 2026 FabricMC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package net.fabricmc.discord.ioimpl.jda;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;

import net.fabricmc.discord.bot.command.Command;
import net.fabricmc.discord.bot.command.UsageParser.FloatingArgNode;
import net.fabricmc.discord.bot.command.UsageParser.Node;
import net.fabricmc.discord.bot.command.UsageParser.OrNode;
import net.fabricmc.discord.bot.command.UsageParser.PlainNode;
import net.fabricmc.discord.bot.command.UsageParser.VarNode;
import net.fabricmc.discord.io.Discord;
import net.fabricmc.discord.io.DiscordImplUtil;
import net.fabricmc.discord.io.GlobalEventHolder;
import net.fabricmc.discord.io.Permission;
import net.fabricmc.discord.io.Server;

public class DiscordImpl implements Discord {
	private final JDA wrapped;
	private final GlobalEventHolder globalEvents;
	private volatile UserImpl yourself;

	DiscordImpl(JDA wrapped, GlobalEventHolder globalEvents) {
		Objects.requireNonNull(wrapped, "null wrapped");
		Objects.requireNonNull(globalEvents, "null globalEvents");

		this.wrapped = wrapped;
		this.globalEvents = globalEvents;
	}

	@Override
	public GlobalEventHolder getGlobalEvents() {
		return globalEvents;
	}

	@Override
	public ServerImpl getServer(long id) {
		return ServerImpl.wrap(wrapped.getGuildById(id), this);
	}

	@Override
	public Collection<? extends Server> getServers() {
		return DiscordImplUtil.wrap(wrapped.getGuilds(), s -> ServerImpl.wrap(s, this));
	}

	@Override
	public UserImpl getUser(long id, boolean fetch) {
		return UserImpl.wrap(fetch ? wrapped.retrieveUserById(id).complete() : wrapped.getUserById(id), this);
	}

	@Override
	public UserImpl getYourself() {
		UserImpl ret = yourself;

		if (ret == null) {
			ret = UserImpl.wrap(wrapped.getSelfUser(), this);
			yourself = ret;
		}

		return ret;
	}

	@Override
	public void setActivity(String activity) {
		wrapped.getPresence().setActivity(Activity.customStatus(activity));
	}

	public void createSlashCommand(Command command, Node node) {
		SlashCommandData data = Commands.slash(command.name(), command.shortHelp() != null ? command.shortHelp() : "");

		Set<Permission> perms = command.discordPermissions();

		if (perms != null) {
			data.setDefaultPermissions(DefaultMemberPermissions.enabledFor(Permission.toMask(perms)));
		}

		do {
			if (node instanceof PlainNode pn) {
				data.addOptions(new OptionData(OptionType.STRING, "operation", "select operation", !node.isOptional(), true).addChoice(pn.content, pn.content));
			} else if (node instanceof VarNode vn) {
				data.addOptions(new OptionData(OptionType.STRING, vn.variable, "specify "+vn.variable, !node.isOptional()));
			} else if (node instanceof FloatingArgNode fn) {
				if (fn.value == null) {
					data.addOptions(new OptionData(OptionType.STRING, fn.key, "enable "+fn.key, !node.isOptional(), true).addChoice(fn.key, fn.key));
				} else {
					data.addOptions(new OptionData(OptionType.STRING, fn.key, "specify "+fn.key, !node.isOptional()));
				}
			} else if (node instanceof OrNode on) {
				boolean allPlain = true;
				boolean allSingle = true;

				for (Node n : on) {
					if (!(n instanceof PlainNode)) {
						allPlain = false;
					}

					if (n.hasNext()) {
						allSingle = false;
					}
				}

				if (allPlain && allSingle) {
					List<net.dv8tion.jda.api.interactions.commands.Command.Choice> choices = new ArrayList<>(on.size());

					for (Node n : on) {
						PlainNode pn = (PlainNode) n;

						choices.add(new net.dv8tion.jda.api.interactions.commands.Command.Choice(pn.content, pn.content));
					}

					data.addOptions(new OptionData(OptionType.STRING, "operation", "select operation", !node.isOptional(), true).addChoices(choices));
				} else if (allPlain && !allSingle) {
					List<SubcommandData> subCommands = new ArrayList<>(on.size());

					for (Node n : on) {
						PlainNode pn = (PlainNode) n;
						SubcommandData subCmd = new SubcommandData(pn.content, pn.content);
						// TODO: handle n.next
						subCommands.add(subCmd);
					}

					data.addSubcommands(subCommands);
				} else {
					// TODO: implement
				}
			}
		} while ((node = node.getNext()) != null);

		wrapped.updateCommands().addCommands(data).complete();
	}

	@Override
	public String toString() {
		return wrapped.toString();
	}

	JDA unwrap() {
		return wrapped;
	}
}
