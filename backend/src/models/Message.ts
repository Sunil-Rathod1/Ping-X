import mongoose, { Schema, Document } from 'mongoose';

export interface IReaction {
  userId: string;
  emoji: string;
}

export interface IMessage extends Document {
  conversationId: mongoose.Types.ObjectId;
  senderId: mongoose.Types.ObjectId;
  senderName?: string;
  messageType: 'TEXT' | 'IMAGE' | 'VIDEO' | 'AUDIO' | 'DOCUMENT';
  content: string;
  mediaUrl?: string;
  status: 'SENT' | 'DELIVERED' | 'READ';
  replyTo?: mongoose.Types.ObjectId;
  replyToContent?: string;
  replyToSenderName?: string;
  replyToSenderId?: string;
  isEdited: boolean;
  isDeleted: boolean;
  isForwarded: boolean;
  deletedFor: string[];
  reactions: IReaction[];
}

const ReactionSchema = new Schema(
  {
    userId: { type: String, required: true },
    emoji: { type: String, required: true },
  },
  { _id: false }
);

const MessageSchema: Schema = new Schema(
  {
    conversationId: { type: Schema.Types.ObjectId, ref: 'Conversation', required: true },
    senderId: { type: Schema.Types.ObjectId, ref: 'User', required: true },
    senderName: { type: String },
    messageType: {
      type: String,
      enum: ['TEXT', 'IMAGE', 'VIDEO', 'AUDIO', 'DOCUMENT'],
      default: 'TEXT'
    },
    content: { type: String, required: true },
    mediaUrl: { type: String },
    status: {
      type: String,
      enum: ['SENT', 'DELIVERED', 'READ'],
      default: 'SENT'
    },
    replyTo: { type: Schema.Types.ObjectId, ref: 'Message' },
    replyToContent: { type: String },
    replyToSenderName: { type: String },
    replyToSenderId: { type: String },
    isEdited: { type: Boolean, default: false },
    isDeleted: { type: Boolean, default: false },
    isForwarded: { type: Boolean, default: false },
    deletedFor: [{ type: String }],
    reactions: { type: [ReactionSchema], default: [] },
  },
  { timestamps: true }
);

export default mongoose.model<IMessage>('Message', MessageSchema);
