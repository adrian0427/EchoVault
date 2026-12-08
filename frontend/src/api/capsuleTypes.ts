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
  status: 'PENDING'
}

export type ReceivedCapsule = {
  id: string
  title: string
  sender: string
  unlockDateTime: string
  status: 'PENDING' | 'LOCKED' | 'UNLOCKED'
}