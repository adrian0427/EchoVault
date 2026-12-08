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
