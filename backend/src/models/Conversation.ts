import mongoose, { Schema, Document } from 'mongoose';

export interface IConversation extends Document {
  isGroup: boolean;
  name?: string; // Only for groups
  participants: mongoose.Types.ObjectId[];
  admins: mongoose.Types.ObjectId[];
  createdBy?: mongoose.Types.ObjectId;
  lastMessage?: mongoose.Types.ObjectId;
  deletedFor: string[];
}

const ConversationSchema: Schema = new Schema(
  {
    isGroup: { type: Boolean, default: false },
    name: { type: String },
    participants: [{ type: Schema.Types.ObjectId, ref: 'User' }],
    admins: [{ type: Schema.Types.ObjectId, ref: 'User' }],
    createdBy: { type: Schema.Types.ObjectId, ref: 'User' },
    lastMessage: { type: Schema.Types.ObjectId, ref: 'Message' },
    deletedFor: [{ type: String }],
  },
  { timestamps: true }
);

export default mongoose.model<IConversation>('Conversation', ConversationSchema);
