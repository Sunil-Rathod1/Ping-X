import { Server, Socket } from 'socket.io';
import jwt from 'jsonwebtoken';
import User from '../models/User';
import Message from '../models/Message';
import Conversation from '../models/Conversation';
import { formatMessage, broadcastToConversationAndParticipants } from '../utils/chatHelpers';

export const setupSocket = (io: Server) => {
  // Middleware for auth
  io.use(async (socket, next) => {
    try {
      const token = socket.handshake.auth?.token || socket.handshake.query?.token;
      if (!token) {
        return next(new Error('Authentication error: Token required'));
      }

      const decoded = jwt.verify(token, process.env.JWT_SECRET || 'super_secret_jwt_key_for_nexchat') as { id: string };
      socket.data.userId = decoded.id;
      next();
    } catch (error) {
      console.error('Socket auth failed:', error);
      next(new Error('Authentication error'));
    }
  });

  io.on('connection', async (socket: Socket) => {
    const userId = socket.data.userId;
    console.log(`User connected: ${userId} (Socket ID: ${socket.id})`);

    // Update user status & cache sender display name on socket
    try {
      const updatedUser = await User.findByIdAndUpdate(
        userId,
        { isOnline: true },
        { new: true }
      ).select('name');
      socket.data.userName = updatedUser?.name || 'Ping-X User';
      socket.broadcast.emit('user_online', { userId });
    } catch (e) {
      console.error('Failed to update user online status:', e);
    }

    // Join user's personal room to receive direct personal notifications
    socket.join(userId);

    // Join conversation room
    socket.on('join_conversation', (conversationId: string) => {
      if (conversationId) {
        socket.join(conversationId);
        console.log(`User ${userId} joined room: ${conversationId}`);
      }
    });

    // Leave conversation room
    socket.on('leave_conversation', (conversationId: string) => {
      if (conversationId) {
        socket.leave(conversationId);
        console.log(`User ${userId} left room: ${conversationId}`);
      }
    });

    // Handle sending a message over Socket (supports Reply & Forward)
    socket.on('send_message', async (data: any, callback?: Function) => {
      try {
        const {
          conversationId,
          content,
          messageType = 'TEXT',
          mediaUrl,
          tempId,
          replyToId,
          replyToContent,
          replyToSenderName,
          replyToSenderId,
          isForwarded = false
        } = data || {};
        if (!conversationId || !content) {
          if (typeof callback === 'function') callback({ error: 'Invalid payload' });
          return;
        }

        const message = await Message.create({
          conversationId,
          senderId: userId,
          senderName: socket.data.userName || 'Ping-X User',
          content,
          messageType,
          mediaUrl,
          status: 'SENT',
          replyTo: replyToId || undefined,
          replyToContent: replyToContent || undefined,
          replyToSenderName: replyToSenderName || undefined,
          replyToSenderId: replyToSenderId || undefined,
          isForwarded: !!isForwarded
        });

        await Conversation.findByIdAndUpdate(
          conversationId,
          {
            lastMessage: message._id,
            deletedFor: [],
            updatedAt: new Date()
          },
          { new: true }
        );

        const formatted = formatMessage(message, tempId || null);

        // Acknowledge immediately to the sender so PENDING -> SENT transitions instantaneously
        if (typeof callback === 'function') {
          callback(formatted);
        }

        // Broadcast to the conversation room AND all participants' personal rooms
        await broadcastToConversationAndParticipants(io, conversationId, 'receive_message', formatted);
      } catch (error) {
        console.error('Socket send_message error:', error);
        if (typeof callback === 'function') callback({ error: 'Server error' });
      }
    });

    // React to a message with an emoji (toggles if same emoji, replaces if different)
    socket.on('react_message', async (data: any) => {
      try {
        const { messageId, conversationId, emoji } = data || {};
        if (!messageId || !conversationId || !emoji) return;

        const message = await Message.findById(messageId);
        if (!message || message.isDeleted) return;

        const existingIndex = message.reactions.findIndex((r: any) => r.userId === userId);
        if (existingIndex >= 0) {
          if (message.reactions[existingIndex].emoji === emoji) {
            message.reactions.splice(existingIndex, 1);
          } else {
            message.reactions[existingIndex].emoji = emoji;
          }
        } else {
          message.reactions.push({ userId, emoji });
        }

        await message.save();

        await broadcastToConversationAndParticipants(io, conversationId, 'message_reaction_update', {
          messageId: message._id.toString(),
          conversationId,
          reactions: message.reactions.map((r: any) => ({ userId: r.userId, emoji: r.emoji }))
        });
      } catch (e) {
        console.error('react_message error:', e);
      }
    });

    // Edit an existing message (sender only)
    socket.on('edit_message', async (data: any) => {
      try {
        const { messageId, conversationId, newContent } = data || {};
        if (!messageId || !conversationId || !newContent?.trim()) return;

        const message = await Message.findById(messageId);
        if (!message || message.senderId.toString() !== userId || message.isDeleted) return;

        message.content = newContent.trim();
        message.isEdited = true;
        await message.save();

        await broadcastToConversationAndParticipants(io, conversationId, 'message_edited', {
          messageId: message._id.toString(),
          conversationId,
          newContent: message.content,
          isEdited: true
        });
      } catch (e) {
        console.error('edit_message error:', e);
      }
    });

    // Delete message (for everyone or for self)
    socket.on('delete_message', async (data: any) => {
      try {
        const { messageId, conversationId, deleteForEveryone } = data || {};
        if (!messageId || !conversationId) return;

        const message = await Message.findById(messageId);
        if (!message) return;

        if (deleteForEveryone && message.senderId.toString() === userId) {
          message.isDeleted = true;
          message.content = 'This message was deleted';
          message.mediaUrl = undefined;
          message.reactions = [];
          await message.save();

          await broadcastToConversationAndParticipants(io, conversationId, 'message_deleted', {
            messageId: message._id.toString(),
            conversationId,
            deleteForEveryone: true
          });
        } else {
          if (!message.deletedFor.includes(userId)) {
            message.deletedFor.push(userId);
            await message.save();
          }
        }
      } catch (e) {
        console.error('delete_message error:', e);
      }
    });

    // Delivered receipt: recipient device confirms reception (never downgrade READ -> DELIVERED)
    socket.on('message_delivered', async (data: any) => {
      try {
        const { messageId, conversationId, senderId } = data || {};
        if (messageId) {
          const updated = await Message.findOneAndUpdate(
            { _id: messageId, status: 'SENT' },
            { status: 'DELIVERED' },
            { new: true }
          );
          if (updated && senderId) {
            io.to(senderId.toString()).emit('message_status_update', {
              messageId,
              conversationId,
              status: 'DELIVERED'
            });
          }
        }
      } catch (e) {
        console.error('message_delivered error:', e);
      }
    });

    // Seen / Read receipt: recipient opens conversation
    socket.on('mark_read', async (data: any) => {
      try {
        const { conversationId } = data || {};
        if (conversationId) {
          const result = await Message.updateMany(
            { conversationId, senderId: { $ne: userId }, status: { $ne: 'READ' } },
            { status: 'READ' }
          );
          const payload = {
            conversationId,
            readBy: userId
          };
          io.to(conversationId).emit('messages_read', payload);

          const conversation = await Conversation.findById(conversationId).select('participants');
          if (conversation && conversation.participants) {
            conversation.participants.forEach((pId: any) => {
              const pIdStr = pId?.toString();
              if (pIdStr && pIdStr !== userId) {
                io.to(pIdStr).emit('messages_read', payload);
              }
            });
          }
          if (result.modifiedCount > 0) {
            console.log(`Marked ${result.modifiedCount} messages READ in ${conversationId} by ${userId}`);
          }
        }
      } catch (e) {
        console.error('mark_read error:', e);
      }
    });

    // Helper to broadcast typing events to both conversation room and participants' personal rooms
    const broadcastTyping = async (event: 'typing_start' | 'typing_stop', conversationId: string) => {
      try {
        if (!conversationId) return;
        const payload = { conversationId, userId, userName: socket.data.userName || 'Someone' };
        socket.to(conversationId).emit(event, payload);
        const conversation = await Conversation.findById(conversationId).select('participants');
        conversation?.participants?.forEach((pId: any) => {
          const pIdStr = pId?.toString();
          if (pIdStr && pIdStr !== userId) {
            io.to(pIdStr).emit(event, payload);
          }
        });
      } catch (e) {
        console.error(`${event} error:`, e);
      }
    };

    // Typing indicators
    socket.on('typing_start', (data: any) => {
      const { conversationId } = data || {};
      if (conversationId) broadcastTyping('typing_start', conversationId);
    });

    socket.on('typing_stop', (data: any) => {
      const { conversationId } = data || {};
      if (conversationId) broadcastTyping('typing_stop', conversationId);
    });

    socket.on('disconnect', async () => {
      console.log(`User disconnected: ${userId}`);
      try {
        const remainingSockets = io.sockets.adapter.rooms.get(userId)?.size || 0;
        if (remainingSockets === 0) {
          await User.findByIdAndUpdate(userId, {
            isOnline: false,
            lastSeen: new Date()
          });
          socket.broadcast.emit('user_offline', { userId, lastSeen: new Date().getTime() });
        }
      } catch (e) {
        console.error('Failed to update user offline status:', e);
      }
    });
  });
};
