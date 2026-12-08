import { Server } from 'socket.io';
import Conversation from '../models/Conversation';

export const formatMessage = (m: any, tempId: string | null = null) => {
  const senderIdStr = m.senderId?._id ? m.senderId._id.toString() : m.senderId?.toString();
  const senderName = m.senderId?.name || m.senderName || null;
  return {
    id: m._id.toString(),
    tempId: tempId || null,
    conversationId: m.conversationId.toString(),
    senderId: senderIdStr,
    senderName,
    content: m.isDeleted ? 'This message was deleted' : m.content,
    messageType: m.messageType || 'TEXT',
    mediaUrl: m.isDeleted ? null : (m.mediaUrl || null),
    status: m.status || 'SENT',
    createdAt: m.createdAt ? new Date(m.createdAt).getTime() : Date.now(),
    replyToId: m.replyTo ? m.replyTo.toString() : null,
    replyToContent: m.isDeleted ? null : (m.replyToContent || null),
    replyToSenderName: m.isDeleted ? null : (m.replyToSenderName || null),
    replyToSenderId: m.isDeleted ? null : (m.replyToSenderId || null),
    isEdited: !!m.isEdited,
    isDeleted: !!m.isDeleted,
    isForwarded: !!m.isForwarded,
    reactions: Array.isArray(m.reactions)
      ? m.reactions.map((r: any) => ({ userId: r.userId, emoji: r.emoji }))
      : []
  };
};

export const broadcastToConversationAndParticipants = async (
  io: Server,
  conversationId: string,
  event: string,
  payload: any
) => {
  io.to(conversationId).emit(event, payload);
  const conversation = await Conversation.findById(conversationId).select('participants');
  if (conversation && conversation.participants) {
    conversation.participants.forEach((pId: any) => {
      const pIdStr = pId?.toString();
      if (pIdStr) {
        io.to(pIdStr).emit(event, payload);
      }
    });
  }
};
