import mongoose, { Schema, Document } from 'mongoose';

export interface IUser extends Document {
  phoneNumber: string;
  passwordHash?: string;
  name: string;
  profileImage?: string;
  about?: string;
  lastSeen: Date;
  isOnline: boolean;
  otp?: string;
  otpExpiresAt?: Date;
}

const UserSchema: Schema = new Schema(
  {
    phoneNumber: { type: String, required: true, unique: true },
    passwordHash: { type: String, required: false },
    name: { type: String, required: false, default: 'Ping-X User' },
    profileImage: { type: String, default: '' },
    about: { type: String, default: 'Hey there! I am using Ping-X.' },
    lastSeen: { type: Date, default: Date.now },
    isOnline: { type: Boolean, default: false },
    otp: { type: String, required: false },
    otpExpiresAt: { type: Date, required: false },
  },
  { timestamps: true }
);

export default mongoose.model<IUser>('User', UserSchema);
