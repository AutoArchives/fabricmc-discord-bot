/*
 * Copyright (c) 2021, 2022 FabricMC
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

package net.fabricmc.discord.bot.command.mod;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Collection;
import java.util.List;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;

import net.fabricmc.discord.bot.DiscordBot;
import net.fabricmc.discord.bot.command.mod.ActionTarget.Type;
import net.fabricmc.discord.bot.database.query.ActionQueries;
import net.fabricmc.discord.io.DiscordException;
import net.fabricmc.discord.io.InvalidMemberException;
import net.fabricmc.discord.io.InvalidUserException;
import net.fabricmc.discord.io.Member;
import net.fabricmc.discord.io.Server;
import net.fabricmc.discord.io.Server.Ban;

public enum UserActionType implements ActionType {
	BAN("ban", true, false, true, true, false) {
		@Override
		protected void activate(Server server, @Nullable Member target, long targetDiscordUserId, @Nullable String reason, DiscordBot bot) throws DiscordException {
			if (NOP_MODE) return;

			try {
				server.ban(targetDiscordUserId, Duration.ZERO, reason);
			} catch (DiscordException e) {
				if (e.getCode() == 30035 // Maximum number of bans for non-guild members have been exceeded
						&& (target != null || (target = server.getMember(targetDiscordUserId)) != null)) {
					LOGGER.info("Using kick instead of ban since Discord's ban limit is exhaused");

					try {
						target.kick(reason);
					} catch (InvalidMemberException e2) { }
				} else {
					throw e;
				}
			}
		}

		@Override
		protected void deactivate(Server server, long targetDiscordUserId, @Nullable String reason, DiscordBot bot) throws DiscordException {
			if (!NOP_MODE) server.unban(targetDiscordUserId, reason);
		}

		@Override
		protected boolean isActive(Server server, long targetDiscordUserId, DiscordBot bot) {
			return server.getBan(targetDiscordUserId) != null;
		}

		@Override
		public ActivateResult reactivate(Server server, Collection<ActionReactivationData> actions, DiscordBot bot) throws DiscordException {
			if (actions.size() < 10) return super.reactivate(server, actions, bot);

			LongSet bannedIds = new LongOpenHashSet();

			for (Ban ban : server.getBans()) {
				bannedIds.add(ban.user().getId());
			}

			LongList invalidTargetDiscordIds = new LongArrayList();
			LongList targetedDiscordIds = new LongArrayList();

			for (ActionReactivationData action : actions) {
				if (bannedIds.contains(action.targetDiscordId())) continue;

				try {
					activate(server, (Member) null, action.targetDiscordId(), action.reason(), bot);
					targetedDiscordIds.add(action.targetDiscordId());
				} catch (InvalidUserException e) {
					invalidTargetDiscordIds.add(action.targetDiscordId());
				}
			}

			return new ActivateResult(true, targetedDiscordIds, invalidTargetDiscordIds, null);
		}
	},
	KICK("kick", false, true, false, true, false) {
		@Override
		protected void activate(Server server, @Nullable Member target, long targetDiscordUserId, @Nullable String reason, DiscordBot bot) throws DiscordException {
			if (!NOP_MODE) target.kick(reason);
		}
	},
	MUTE("mute", true, true, true, false, false) {
		@Override
		protected void activate(Server server, @Nullable Member target, long targetDiscordUserId, @Nullable String reason, DiscordBot bot) throws DiscordException {
			if (!NOP_MODE) ActionUtil.addRole(target, ActionRole.MUTE, reason, bot);
		}

		@Override
		protected void deactivate(Server server, long targetDiscordUserId, @Nullable String reason, DiscordBot bot) throws DiscordException {
			if (NOP_MODE) return;

			Member target = server.getMember(targetDiscordUserId);

			if (target!= null) ActionUtil.removeRole(target, ActionRole.MUTE, reason, bot);
		}

		@Override
		protected boolean isActive(Server server, long targetDiscordUserId, DiscordBot bot) {
			Member target = server.getMember(targetDiscordUserId);

			return target != null && ActionUtil.hasRole(target, ActionRole.MUTE, bot);
		}
	},
	META_MUTE("metaMute", true, true) {
		@Override
		protected void activate(Server server, @Nullable Member target, long targetDiscordUserId, @Nullable String reason, DiscordBot bot) throws DiscordException {
			if (!NOP_MODE) ActionUtil.addRole(target, ActionRole.META_MUTE, reason, bot);
		}

		@Override
		protected void deactivate(Server server, long targetDiscordUserId, @Nullable String reason, DiscordBot bot) throws DiscordException {
			if (NOP_MODE) return;

			Member target = server.getMember(targetDiscordUserId);

			if (target!= null) ActionUtil.removeRole(target, ActionRole.META_MUTE, reason, bot);
		}

		@Override
		protected boolean isActive(Server server, long targetDiscordUserId, DiscordBot bot) {
			Member target = server.getMember(targetDiscordUserId);

			return target != null && ActionUtil.hasRole(target, ActionRole.META_MUTE, bot);
		}
	},
	REACTION_MUTE("reactionMute", true, true) {
		@Override
		protected void activate(Server server, @Nullable Member target, long targetDiscordUserId, @Nullable String reason, DiscordBot bot) throws DiscordException {
			if (!NOP_MODE) ActionUtil.addRole(target, ActionRole.REACTION_MUTE, reason, bot);
		}

		@Override
		protected void deactivate(Server server, long targetDiscordUserId, @Nullable String reason, DiscordBot bot) throws DiscordException {
			if (NOP_MODE) return;

			Member target = server.getMember(targetDiscordUserId);

			if (target!= null) ActionUtil.removeRole(target, ActionRole.REACTION_MUTE, reason, bot);
		}

		@Override
		protected boolean isActive(Server server, long targetDiscordUserId, DiscordBot bot) {
			Member target = server.getMember(targetDiscordUserId);

			return target != null && ActionUtil.hasRole(target, ActionRole.REACTION_MUTE, bot);
		}
	},
	REQUESTS_MUTE("requestsMute", true, true) {
		@Override
		protected void activate(Server server, @Nullable Member target, long targetDiscordUserId, @Nullable String reason, DiscordBot bot) throws DiscordException {
			if (!NOP_MODE) ActionUtil.addRole(target, ActionRole.REQUESTS_MUTE, reason, bot);
		}

		@Override
		protected void deactivate(Server server, long targetDiscordUserId, @Nullable String reason, DiscordBot bot) throws DiscordException {
			if (NOP_MODE) return;

			Member target = server.getMember(targetDiscordUserId);

			if (target!= null) ActionUtil.removeRole(target, ActionRole.REQUESTS_MUTE, reason, bot);
		}

		@Override
		protected boolean isActive(Server server, long targetDiscordUserId, DiscordBot bot) {
			Member target = server.getMember(targetDiscordUserId);

			return target != null && ActionUtil.hasRole(target, ActionRole.REQUESTS_MUTE, bot);
		}
	},
	SUPPORT_MUTE("supportMute", true, true) {
		@Override
		protected void activate(Server server, @Nullable Member target, long targetDiscordUserId, @Nullable String reason, DiscordBot bot) throws DiscordException {
			if (!NOP_MODE) ActionUtil.addRole(target, ActionRole.SUPPORT_MUTE, reason, bot);
		}

		@Override
		protected void deactivate(Server server, long targetDiscordUserId, @Nullable String reason, DiscordBot bot) throws DiscordException {
			if (NOP_MODE) return;

			Member target = server.getMember(targetDiscordUserId);

			if (target!= null) ActionUtil.removeRole(target, ActionRole.SUPPORT_MUTE, reason, bot);
		}

		@Override
		protected boolean isActive(Server server, long targetDiscordUserId, DiscordBot bot) {
			Member target = server.getMember(targetDiscordUserId);

			return target != null && ActionUtil.hasRole(target, ActionRole.SUPPORT_MUTE, bot);
		}
	},
	NICK_LOCK("nickLock", true, true) {
		@Override
		protected void activate(Server server, @Nullable Member target, long targetDiscordUserId, @Nullable String reason, DiscordBot bot) {
			if (NOP_MODE) return;

			try {
				if (!ActionQueries.addNickLock(bot.getDatabase(), target.getId(), target.getDisplayName())) { // new nicklock gets applied by the caller
					bot.getActionSyncHandler().applyNickLock(target);
				}
			} catch (SQLException e) {
				throw new RuntimeException(e);
			}
		}

		@Override
		protected void deactivate(Server server, long targetDiscordUserId, @Nullable String reason, DiscordBot bot) {
			try {
				if (!NOP_MODE) ActionQueries.removeNickLock(bot.getDatabase(), targetDiscordUserId);
			} catch (SQLException e) {
				throw new RuntimeException(e);
			}
		}

		@Override
		protected boolean isActive(Server server, long targetDiscordUserId, DiscordBot bot) {
			try {
				return ActionQueries.getLockedNick(bot.getDatabase(), targetDiscordUserId) != null;
			} catch (SQLException e) {
				throw new RuntimeException(e);
			}
		}
	},
	WARN("warn", false, true),
	DELETE_MESSAGE("deleteMessage", false, false, false, false, true) {
		@Override
		public boolean requiresTargetPresence() {
			return false;
		}
	},
	RENAME("rename", false, true, false, false, true);

	private static final boolean NOP_MODE = false; // no-op mode for testing

	private static final Logger LOGGER = LogManager.getLogger("userAction");

	public final String id;
	public final boolean hasDuration;
	public final boolean requiresTargetMember;
	private final boolean blocksMessages;
	private final boolean hasDeactivation;
	private final boolean notificationBarrier;
	public final boolean hasDedicatedCommand;

	public static UserActionType parse(String id) {
		for (UserActionType type : UserActionType.values()) {
			if (type.id.equals(id)) return type;
		}

		throw new IllegalArgumentException("invalid user action type: "+id);
	}

	UserActionType(String id, boolean hasDuration, boolean requiresTargetMember) {
		this(id, hasDuration, requiresTargetMember, false, false, false);
	}

	UserActionType(String id, boolean hasDuration, boolean requiresTargetMember, boolean blocksMessages, boolean notificationBarrier, boolean hasDedicatedCommand) {
		this.id = id;
		this.hasDuration = hasDuration;
		this.requiresTargetMember = requiresTargetMember;
		this.blocksMessages = blocksMessages;
		this.hasDeactivation = isMethodOverridden(getClass(), "deactivate");
		this.notificationBarrier = notificationBarrier;
		this.hasDedicatedCommand = hasDedicatedCommand;
	}

	static boolean isMethodOverridden(Class<?> owner, String name) {
		if (owner == UserActionType.class) return false;

		if (hasVirtualMethod(owner, name)) return true; // throws if missing
		if (hasVirtualMethod(owner.getSuperclass(), name)) return false; // ensures the parent has it

		throw new IllegalArgumentException("invalid method: "+name);
	}

	private static boolean hasVirtualMethod(Class<?> owner, String name) {
		boolean ret = false;

		for (Method m : owner.getDeclaredMethods()) {
			if (!m.getName().equals(name)) continue;
			int mod = m.getModifiers();
			if (Modifier.isStatic(mod) || Modifier.isFinal(mod) || Modifier.isPrivate(mod)) continue;

			if (ret) throw new IllegalArgumentException("non-unique virtual method "+name+" in "+owner.getName());

			ret = true;
		}

		return ret;
	}

	@Override
	public final Kind getKind() {
		return Kind.USER;
	}

	@Override
	public final String getId() {
		return id;
	}

	@Override
	public final boolean hasDuration() {
		return hasDuration;
	}

	@Override
	public boolean blocksMessages() {
		return blocksMessages;
	}

	@Override
	public final boolean hasDeactivation() {
		return hasDeactivation;
	}

	@Override
	public boolean isNotificationBarrier() {
		return notificationBarrier;
	}

	@Override
	public final ActivateResult activate(Server server, ActionTarget target, long data, @Nullable String reason, DiscordBot bot) throws DiscordException {
		LongList invalidTargetDiscordIds = new LongArrayList();
		LongList targetedDiscordIds = new LongArrayList();

		if (target.type() == Type.DISCORD_USER) {
			long targetDiscordUserId = target.discordUserId();
			Member user = server.getMember(targetDiscordUserId);

			if (!requiresTargetMember || user != null) {
				try {
					activate(server, user, targetDiscordUserId, reason, bot);
					targetedDiscordIds.add(targetDiscordUserId);
				} catch (InvalidMemberException e) {
					// ignore, user likely left between gathering users and executing the action
				} catch (InvalidUserException e) {
					invalidTargetDiscordIds.add(targetDiscordUserId);
				}
			}
		} else if (requiresTargetMember) {
			List<Member> targets = bot.getUserHandler().getDiscordUsers(target.userId(), server);

			for (Member user : targets) {
				try {
					activate(server, user, user.getId(), reason, bot);
					targetedDiscordIds.add(user.getId());
				} catch (InvalidMemberException e) {
					// ignore, user likely left between gathering users and executing the action
				} catch (InvalidUserException e) {
					invalidTargetDiscordIds.add(user.getId());
				}
			}
		} else {
			LongList targets = bot.getUserHandler().getDiscordUserIds(target.userId());

			for (long id : targets) {
				try {
					activate(server, (Member) null, id, reason, bot);
					targetedDiscordIds.add(id);
				} catch (InvalidMemberException e) {
					// ignore, user likely left between gathering users and executing the action
				} catch (InvalidUserException e) {
					invalidTargetDiscordIds.add(id);
				}
			}
		}

		return new ActivateResult(true, targetedDiscordIds, invalidTargetDiscordIds, null);
	}

	protected void activate(Server server, @Nullable Member target, long targetDiscordUserId, @Nullable String reason, DiscordBot bot) throws DiscordException { }

	@Override
	public final void deactivate(Server server, ActionTarget target, Long resetData, @Nullable String reason, DiscordBot bot) throws DiscordException {
		if (!hasDeactivation) return;

		if (target.type() == Type.DISCORD_USER) {
			deactivate(server, target.discordUserId(), reason, bot);
		} else {
			LongList targets = bot.getUserHandler().getDiscordUserIds(target.userId());

			for (long discordUserId : targets) {
				try {
					deactivate(server, discordUserId, reason, bot);
				} catch (InvalidMemberException e) {
					// ignore, user likely left between gathering users and executing the action
				}
			}
		}
	}

	protected void deactivate(Server server, long targetDiscordUserId, @Nullable String reason, DiscordBot bot) throws DiscordException { }

	@Override
	public final boolean isActive(Server server, ActionTarget target, long data, DiscordBot bot) {
		if (target.type() == Type.DISCORD_USER) {
			return isActive(server, target.discordUserId(), bot);
		} else {
			LongList targets = bot.getUserHandler().getDiscordUserIds(target.userId());
			boolean ret = false;

			for (long discordUserId : targets) {
				ret |= isActive(server, discordUserId, bot);
			}

			return ret;
		}
	}

	protected boolean isActive(Server server, long targetDiscordUserId, DiscordBot bot) {
		return false;
	}

	@Override
	public ActivateResult reactivate(Server server, Collection<ActionReactivationData> actions, DiscordBot bot) throws DiscordException {
		LongList invalidTargetDiscordIds = new LongArrayList();
		LongList targetedDiscordIds = new LongArrayList();

		for (ActionReactivationData action : actions) {
			if (isActive(server, action.targetDiscordId(), bot)) {
				continue;
			}

			ActivateResult res = activate(server, ActionTarget.ofDiscordUser(action.targetDiscordId()), action.data(), action.reason(), bot);
			targetedDiscordIds.addAll(res.targetedDiscordIds());
			invalidTargetDiscordIds.addAll(res.invalidTargetDiscordIds());
		}

		return new ActivateResult(true, targetedDiscordIds, invalidTargetDiscordIds, null);
	}
}
