export type DemoUser = 'user1' | 'user2'

export type CapsuleStatus = 'PENDING' | 'LOCKED' | 'UNLOCKED'

export type CapsuleCreateRequest = {
  title: string
  message: string
  recipient: string
  unlockDateTime: string
}

export type CapsuleCreateResponse = {
  id: string
  title: string
  recipient: string
  unlockDateTime: string
  status: CapsuleStatus
}

export type ReceivedCapsule = {
  id: string
  title: string
  sender: string
  unlockDateTime: string
  status: CapsuleStatus
}

export type Notification = {
  recipientId: string
  notificationId: string
  capsuleId: string
  senderId: string
  title: string
  eventType: string
  unlockDateTime: string
  unlockedAt: string
  message: string
  createdAt: string
}

export type CapsuleDetail = {
  id: string
  title: string
  message: string
  sender: string
  unlockDateTime: string
  unlockedAt: string
  status: 'UNLOCKED'
}
