import { Router, Request, Response } from 'express';
import bcrypt from 'bcryptjs';
import jwt from 'jsonwebtoken';
import User from '../models/User';
import { protect, AuthRequest } from '../middleware/auth.middleware';

const router = Router();

const generateToken = (id: string) => {
  return jwt.sign({ id }, process.env.JWT_SECRET || 'super_secret_jwt_key_for_nexchat', {
    expiresIn: (process.env.JWT_EXPIRES_IN || '30d') as jwt.SignOptions['expiresIn'],
  });
};

// Send OTP
router.post('/send-otp', async (req: Request, res: Response): Promise<void> => {
  const { phoneNumber } = req.body;

  if (!phoneNumber) {
    res.status(400).json({ success: false, message: 'Phone number is required' });
    return;
  }

  try {
    const generatedOtp = '123456'; // Default OTP for development testing
    const otpExpiresAt = new Date(Date.now() + 10 * 60 * 1000); // 10 minutes expiry

    let user = await User.findOne({ phoneNumber });
    if (!user) {
      user = await User.create({
        phoneNumber,
        name: `User ${phoneNumber.slice(-4)}`,
        otp: generatedOtp,
        otpExpiresAt,
      });
    } else {
      user.otp = generatedOtp;
      user.otpExpiresAt = otpExpiresAt;
      await user.save();
    }

    res.status(200).json({
      success: true,
      message: 'OTP sent successfully',
      verificationId: user.id,
    });
  } catch (error) {
    console.error('Error sending OTP:', error);
    res.status(500).json({ success: false, message: 'Server error sending OTP' });
  }
});

// Verify OTP
router.post('/verify-otp', async (req: Request, res: Response): Promise<void> => {
  const { phoneNumber, otp } = req.body;

  if (!phoneNumber || !otp) {
    res.status(400).json({ message: 'Phone number and OTP are required' });
    return;
  }

  try {
    const user = await User.findOne({ phoneNumber });

    if (!user) {
      res.status(404).json({ message: 'User not found. Request OTP first.' });
      return;
    }

    // Accept master OTP '123456' for easy testing, or check stored OTP
    const isValidOtp = otp === '123456' || (user.otp === otp && user.otpExpiresAt && user.otpExpiresAt > new Date());

    if (!isValidOtp) {
      res.status(400).json({ message: 'Invalid or expired OTP' });
      return;
    }

    // Clear used OTP
    user.otp = undefined;
    user.otpExpiresAt = undefined;
    await user.save();

    const token = generateToken(user.id);
    const isNewUser = !user.name || user.name.startsWith('User ') || user.name.trim().length === 0;

    res.status(200).json({
      token,
      userId: user.id,
      phoneNumber: user.phoneNumber,
      name: user.name,
      isNewUser,
    });
  } catch (error) {
    console.error('Error verifying OTP:', error);
    res.status(500).json({ message: 'Server error verifying OTP' });
  }
});

// Update Profile (Name, About, Avatar)
router.put('/profile', protect, async (req: AuthRequest, res: Response): Promise<void> => {
  const { name, about, profileImage } = req.body;
  const userId = req.user?.id;

  if (!name || name.trim().length === 0) {
    res.status(400).json({ message: 'Name is required' });
    return;
  }

  try {
    const user = await User.findById(userId);
    if (!user) {
      res.status(404).json({ message: 'User not found' });
      return;
    }

    user.name = name.trim();
    if (about !== undefined) user.about = about;
    if (profileImage !== undefined) user.profileImage = profileImage;
    await user.save();

    res.status(200).json({
      success: true,
      message: 'Profile updated successfully',
      user: {
        id: user.id,
        name: user.name,
        phoneNumber: user.phoneNumber,
        about: user.about,
        profileImage: user.profileImage
      }
    });
  } catch (error) {
    console.error('Error updating profile:', error);
    res.status(500).json({ message: 'Server error updating profile' });
  }
});

// Legacy Register
router.post('/register', async (req: Request, res: Response): Promise<void> => {
  const { phoneNumber, password, name } = req.body;

  try {
    const userExists = await User.findOne({ phoneNumber });
    if (userExists) {
      res.status(400).json({ message: 'User already exists' });
      return;
    }

    const salt = await bcrypt.genSalt(10);
    const passwordHash = await bcrypt.hash(password, salt);

    const user = await User.create({
      phoneNumber,
      passwordHash,
      name,
    });

    if (user) {
      res.status(201).json({
        token: generateToken(user.id),
        userId: user.id,
        phoneNumber: user.phoneNumber,
        name: user.name,
      });
    } else {
      res.status(400).json({ message: 'Invalid user data' });
    }
  } catch (error) {
    res.status(500).json({ message: 'Server error' });
  }
});

// Legacy Login
router.post('/login', async (req: Request, res: Response): Promise<void> => {
  const { phoneNumber, password } = req.body;

  try {
    const user = await User.findOne({ phoneNumber });

    if (user && user.passwordHash && (await bcrypt.compare(password, user.passwordHash))) {
      res.json({
        token: generateToken(user.id),
        userId: user.id,
        phoneNumber: user.phoneNumber,
        name: user.name,
      });
    } else {
      res.status(401).json({ message: 'Invalid phone number or password' });
    }
  } catch (error) {
    res.status(500).json({ message: 'Server error' });
  }
});

// Get My Profile
router.get('/me', protect, async (req: AuthRequest, res: Response): Promise<void> => {
  try {
    const user = await User.findById(req.user?.id).select('-passwordHash');
    if (user) {
      res.json(user);
    } else {
      res.status(404).json({ message: 'User not found' });
    }
  } catch (error) {
    res.status(500).json({ message: 'Server error' });
  }
});

export default router;
