import { Router, Request, Response } from 'express';
import Conversation from '../models/Conversation';
import Message from '../models/Message';
import User from '../models/User';
import { protect, AuthRequest } from '../middleware/auth.middleware';
import { io } from '../server';
import { formatMessage, broadcastToConversationAndParticipants } from '../utils/chatHelpers';

const router = Router();

// Helper to format conversation response
const formatConversation = (c: any, currentUserId: string) => {
  const otherUser = c.participants?.find((p: any) => p._id && p._id.toString() !== currentUserId);
  const rawLastMsg = c.lastMessage;
  const isLastMsgHiddenForUser =
    Array.isArray(rawLastMsg?.deletedFor) && rawLastMsg.deletedFor.includes(currentUserId);
  const lastMsg = isLastMsgHiddenForUser ? null : rawLastMsg;
  const lastMsgSenderId = lastMsg?.senderId?._id
    ? lastMsg.senderId._id.toString()
    : (lastMsg?.senderId ? lastMsg.senderId.toString() : null);
  const lastMsgSenderName =
    lastMsg?.senderId?.name ||
    lastMsg?.senderName ||
    (lastMsgSenderId
      ? c.participants?.find((p: any) => (p._id ? p._id.toString() : p.toString()) === lastMsgSenderId)?.name
      : null) ||
    null;

  const formattedParticipants = (c.participants || []).map((p: any) => {
    if (p && p._id) {
      return {
        id: p._id.toString(),
        name: p.name || 'Ping-X User',
        phoneNumber: p.phoneNumber || '',
        profileImage: p.profileImage || '',
        isOnline: !!p.isOnline,
        lastSeen: p.lastSeen ? new Date(p.lastSeen).getTime() : 0
      };
    }
    return {
      id: p.toString(),
      name: 'Ping-X User',
      phoneNumber: '',
      profileImage: '',
      isOnline: false,
      lastSeen: 0
    };
  });

  return {
    id: c._id.toString(),
    isGroup: !!c.isGroup,
    name: c.isGroup ? (c.name || 'Group Chat') : (otherUser?.name || otherUser?.phoneNumber || 'Ping-X User'),
    otherUserId: c.isGroup ? '' : (otherUser?._id?.toString() || ''),
    otherUserName: c.isGroup ? (c.name || 'Group Chat') : (otherUser?.name || 'Ping-X User'),
    otherUserPhone: c.isGroup ? '' : (otherUser?.phoneNumber || ''),
    otherUserAvatar: c.isGroup ? '' : (otherUser?.profileImage || ''),
    isOnline: c.isGroup ? formattedParticipants.some((p: any) => p.id !== currentUserId && p.isOnline) : !!otherUser?.isOnline,
    lastMessageText: lastMsg?.isDeleted ? 'This message was deleted' : (lastMsg?.content || ''),
    lastMessageTime: lastMsg?.createdAt ? new Date(lastMsg.createdAt).getTime() : (c.updatedAt ? new Date(c.updatedAt).getTime() : Date.now()),
    lastMessageSenderId: lastMsgSenderId,
    lastMessageSenderName: lastMsgSenderName,
    lastMessageStatus: lastMsg?.status || null,
    participantIds: formattedParticipants.map((p: any) => p.id),
    participants: formattedParticipants,
    adminIds: (c.admins || []).map((a: any) => (a?._id ? a._id.toString() : a.toString())),
    lastMessageId: lastMsg?._id ? lastMsg._id.toString() : null,
    updatedAt: c.updatedAt ? new Date(c.updatedAt).getTime() : Date.now()
  };
};

// Search or list registered users (for Contacts / New Chat)
router.get('/users', protect, async (req: AuthRequest, res: Response): Promise<void> => {
  try {
    const currentUserId = req.user?.id;
    const query = req.query.q as string;

    const filter: any = { _id: { $ne: currentUserId } };
    if (query && query.trim().length > 0) {
      filter.$or = [
        { name: { $regex: query, $options: 'i' } },
        { phoneNumber: { $regex: query, $options: 'i' } }
      ];
    }

    const users = await User.find(filter)
      .select('name phoneNumber profileImage about isOnline lastSeen')
      .sort({ name: 1 })
      .limit(50);

    const formatted = users.map(u => ({
      id: u._id.toString(),
      name: u.name,
      phoneNumber: u.phoneNumber,
      profileImage: u.profileImage || '',
      about: u.about || 'Hey there! I am using Ping-X.',
      isOnline: !!u.isOnline,
      lastSeen: u.lastSeen ? new Date(u.lastSeen).getTime() : Date.now()
    }));

    res.json(formatted);
  } catch (error) {
    console.error('Error fetching users:', error);
    res.status(500).json({ message: 'Server error fetching users' });
  }
});

// Create or get one-to-one conversation
router.post('/conversations', protect, async (req: AuthRequest, res: Response): Promise<void> => {
  const { receiverId } = req.body;
  const senderId = req.user?.id;

  if (!receiverId) {
    res.status(400).json({ message: 'Receiver ID is required' });
    return;
  }

  try {
    let conversation = await Conversation.findOne({
      isGroup: false,
      participants: { $all: [senderId, receiverId] }
    })
    .populate('participants', 'name phoneNumber profileImage isOnline lastSeen')
    .populate('lastMessage');

    if (!conversation) {
      const created = await Conversation.create({
        isGroup: false,
        participants: [senderId, receiverId]
      });

      conversation = await Conversation.findById(created._id)
        .populate('participants', 'name phoneNumber profileImage isOnline lastSeen')
        .populate('lastMessage');
    } else if (senderId && Array.isArray(conversation.deletedFor) && conversation.deletedFor.includes(senderId)) {
      await Conversation.updateOne(
        { _id: conversation._id },
        { $pull: { deletedFor: senderId } }
      );
    }

    if (!conversation) {
      res.status(500).json({ message: 'Failed to create conversation' });
      return;
    }

    res.status(200).json(formatConversation(conversation, senderId!));
  } catch (error) {
    console.error('Error in POST /conversations:', error);
    res.status(500).json({ message: 'Server error' });
  }
});

// Get all conversations for current user
router.get('/conversations', protect, async (req: AuthRequest, res: Response): Promise<void> => {
  try {
    const currentUserId = req.user?.id;
    const conversations = await Conversation.find({
      participants: { $elemMatch: { $eq: currentUserId } },
      deletedFor: { $ne: currentUserId }
    })
    .populate('participants', 'name phoneNumber profileImage isOnline lastSeen')
    .populate({ path: 'lastMessage', populate: { path: 'senderId', select: 'name' } })
    .sort({ updatedAt: -1 });

    // Any SENT messages addressed to currentUserId in these conversations are now DELIVERED to their device
    if (currentUserId && conversations.length > 0) {
      const convIds = conversations.map(c => c._id);
      const pendingDelivery = await Message.find({
        conversationId: { $in: convIds },
        senderId: { $ne: currentUserId },
        status: 'SENT'
      }).select('_id conversationId senderId');

      if (pendingDelivery.length > 0) {
        const msgIds = pendingDelivery.map(m => m._id);
        await Message.updateMany({ _id: { $in: msgIds }, status: 'SENT' }, { status: 'DELIVERED' });
        pendingDelivery.forEach(m => {
          io.to(m.senderId.toString()).emit('message_status_update', {
            messageId: m._id.toString(),
            conversationId: m.conversationId.toString(),
            status: 'DELIVERED'
          });
        });
      }
    }

    const formatted = conversations.map(c => formatConversation(c, currentUserId!));

    res.json(formatted);
  } catch (error) {
    console.error('Error fetching conversations:', error);
    res.status(500).json({ message: 'Server error' });
  }
});

// Get messages for a conversation (also marks incoming unread messages as READ)
router.get('/conversations/:conversationId/messages', protect, async (req: AuthRequest, res: Response): Promise<void> => {
  try {
    const currentUserId = req.user?.id;
    const conversationId = req.params.conversationId;

    if (currentUserId) {
      const updateResult = await Message.updateMany(
        { conversationId, senderId: { $ne: currentUserId }, status: { $ne: 'READ' } },
        { status: 'READ' }
      );
      if (updateResult.modifiedCount > 0) {
        const readPayload = { conversationId, readBy: currentUserId };
        io.to(conversationId).emit('messages_read', readPayload);
        const conv = await Conversation.findById(conversationId).select('participants');
        conv?.participants?.forEach((pId: any) => {
          const pStr = pId?.toString();
          if (pStr && pStr !== currentUserId) {
            io.to(pStr).emit('messages_read', readPayload);
          }
        });
      }
    }

    const messages = await Message.find({
      conversationId,
      deletedFor: { $ne: currentUserId }
    })
      .populate('senderId', 'name profileImage')
      .sort({ createdAt: 1 });

    const formatted = messages.map(m => formatMessage(m));

    res.json(formatted);
  } catch (error) {
    console.error('Error fetching messages:', error);
    res.status(500).json({ message: 'Server error' });
  }
});

// Send a message via REST
router.post('/messages', protect, async (req: AuthRequest, res: Response): Promise<void> => {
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
  } = req.body;
  const senderId = req.user?.id;

  if (!conversationId || !content) {
    res.status(400).json({ message: 'Conversation ID and content are required' });
    return;
  }

  try {
    const sender = await User.findById(senderId).select('name');
    const message = await Message.create({
      conversationId,
      senderId,
      senderName: sender?.name || 'Ping-X User',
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

    await broadcastToConversationAndParticipants(io, conversationId, 'receive_message', formatted);

    res.status(201).json(formatted);
  } catch (error) {
    console.error('Error sending message:', error);
    res.status(500).json({ message: 'Server error' });
  }
});

// Delete conversation and its message history for the current user (and purge DB if all participants deleted)
router.delete('/conversations/:conversationId', protect, async (req: AuthRequest, res: Response): Promise<void> => {
  try {
    const currentUserId = req.user?.id;
    const { conversationId } = req.params;

    if (!currentUserId || !conversationId) {
      res.status(400).json({ message: 'Invalid conversation request' });
      return;
    }

    const conversation = await Conversation.findById(conversationId);
    if (!conversation) {
      res.status(404).json({ message: 'Conversation not found' });
      return;
    }

    const isParticipant = conversation.participants.some((p: any) => p.toString() === currentUserId);
    if (!isParticipant) {
      res.status(403).json({ message: 'Not authorized to delete this conversation' });
      return;
    }

    await Message.updateMany(
      { conversationId },
      { $addToSet: { deletedFor: currentUserId } }
    );

    const updated = await Conversation.findByIdAndUpdate(
      conversationId,
      { $addToSet: { deletedFor: currentUserId } },
      { new: true }
    );

    if (updated) {
      const deletedSet = new Set((updated.deletedFor || []).map((id: any) => id.toString()));
      const allDeleted = updated.participants.every((p: any) => deletedSet.has(p.toString()));
      if (allDeleted) {
        await Message.deleteMany({ conversationId });
        await Conversation.findByIdAndDelete(conversationId);
      }
    }

    io.to(currentUserId).emit('conversation_deleted', { conversationId });

    res.json({ message: 'Conversation deleted', conversationId });
  } catch (error) {
    console.error('Error deleting conversation:', error);
    res.status(500).json({ message: 'Server error deleting conversation' });
  }
});

// Create a group conversation
router.post('/conversations/group', protect, async (req: AuthRequest, res: Response): Promise<void> => {
  try {
    const currentUserId = req.user?.id;
    const { name, participantIds } = req.body || {};

    if (!currentUserId || !name || !name.trim()) {
      res.status(400).json({ message: 'Group name is required' });
      return;
    }

    const otherIds = Array.isArray(participantIds)
      ? participantIds.map((id: any) => String(id).trim()).filter((id: string) => id && id !== currentUserId)
      : [];
    const uniqueParticipants = Array.from(new Set([currentUserId, ...otherIds]));

    if (uniqueParticipants.length < 2) {
      res.status(400).json({ message: 'Select at least 1 other participant to create a group' });
      return;
    }

    const created = await Conversation.create({
      isGroup: true,
      name: name.trim(),
      participants: uniqueParticipants,
      admins: [currentUserId],
      createdBy: currentUserId
    });

    const populated = await Conversation.findById(created._id)
      .populate('participants', 'name phoneNumber profileImage isOnline lastSeen')
      .populate({ path: 'lastMessage', populate: { path: 'senderId', select: 'name' } });

    if (!populated) {
      res.status(500).json({ message: 'Failed to create group' });
      return;
    }

    uniqueParticipants.forEach((pId: string) => {
      io.to(pId).emit('conversation_created', formatConversation(populated, pId));
    });

    res.status(201).json(formatConversation(populated, currentUserId));
  } catch (error) {
    console.error('Error creating group:', error);
    res.status(500).json({ message: 'Server error creating group' });
  }
});

// Update group details / members / leave group
router.patch('/conversations/:conversationId/group', protect, async (req: AuthRequest, res: Response): Promise<void> => {
  try {
    const currentUserId = req.user?.id;
    const { conversationId } = req.params;
    const { name, addParticipantIds, removeParticipantId, leaveGroup } = req.body || {};

    if (!currentUserId || !conversationId) {
      res.status(400).json({ message: 'Invalid request' });
      return;
    }

    const conv = await Conversation.findById(conversationId);
    if (!conv || !conv.isGroup) {
      res.status(404).json({ message: 'Group conversation not found' });
      return;
    }

    const participantStrings = conv.participants.map((p: any) => p.toString());
    if (!participantStrings.includes(currentUserId)) {
      res.status(403).json({ message: 'Not a member of this group' });
      return;
    }

    const adminStrings = (conv.admins || []).map((a: any) => a.toString());
    const isAdmin = adminStrings.length === 0 || adminStrings.includes(currentUserId);

    if (leaveGroup) {
      const remaining = participantStrings.filter(id => id !== currentUserId);
      if (remaining.length === 0) {
        await Message.deleteMany({ conversationId });
        await Conversation.findByIdAndDelete(conversationId);
        io.to(currentUserId).emit('conversation_deleted', { conversationId });
        res.json({ message: 'Group deleted', conversationId });
        return;
      }

      const nextAdmins = adminStrings.filter(id => id !== currentUserId);
      if (nextAdmins.length === 0) {
        nextAdmins.push(remaining[0]);
      }

      await Conversation.findByIdAndUpdate(conversationId, {
        participants: remaining,
        admins: nextAdmins
      });

      io.to(currentUserId).emit('conversation_deleted', { conversationId });

      const updated = await Conversation.findById(conversationId)
        .populate('participants', 'name phoneNumber profileImage isOnline lastSeen')
        .populate({ path: 'lastMessage', populate: { path: 'senderId', select: 'name' } });
      if (updated) {
        remaining.forEach(pId => {
          io.to(pId).emit('group_updated', formatConversation(updated, pId));
        });
      }
      res.json({ message: 'Left group', conversationId });
      return;
    }

    const updateOps: any = {};
    if (name && typeof name === 'string' && name.trim()) {
      updateOps.$set = { ...(updateOps.$set || {}), name: name.trim() };
    }
    if (Array.isArray(addParticipantIds) && addParticipantIds.length > 0) {
      if (!isAdmin) {
        res.status(403).json({ message: 'Only admins can add members' });
        return;
      }
      const cleanIds = addParticipantIds.map((id: any) => String(id).trim()).filter(Boolean);
      updateOps.$addToSet = { participants: { $each: cleanIds } };
      updateOps.$pull = { ...(updateOps.$pull || {}), deletedFor: { $in: cleanIds } };
    }
    if (removeParticipantId && typeof removeParticipantId === 'string') {
      if (!isAdmin && removeParticipantId !== currentUserId) {
        res.status(403).json({ message: 'Only admins can remove members' });
        return;
      }
      await Conversation.findByIdAndUpdate(conversationId, {
        $pull: { participants: removeParticipantId, admins: removeParticipantId }
      });
      io.to(removeParticipantId).emit('conversation_deleted', { conversationId });
    }

    if (Object.keys(updateOps).length > 0) {
      await Conversation.findByIdAndUpdate(conversationId, updateOps);
    }

    const updated = await Conversation.findById(conversationId)
      .populate('participants', 'name phoneNumber profileImage isOnline lastSeen')
      .populate({ path: 'lastMessage', populate: { path: 'senderId', select: 'name' } });

    if (!updated) {
      res.status(404).json({ message: 'Group not found' });
      return;
    }

    updated.participants.forEach((p: any) => {
      const pId = p?._id ? p._id.toString() : p.toString();
      io.to(pId).emit('group_updated', formatConversation(updated, pId));
    });

    res.json(formatConversation(updated, currentUserId));
  } catch (error) {
    console.error('Error updating group:', error);
    res.status(500).json({ message: 'Server error updating group' });
  }
});

export default router;
