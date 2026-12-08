import type {
  CapsuleCreateRequest,
  CapsuleCreateResponse,
  ReceivedCapsule,
} from './capsuleTypes'

import { createMockCapsule } from './mockCapsuleApi'

type DemoUser = 'user1' | 'user2'

type ApiErrorResponse = {
  code?: string
  message?: string
}

export async function createCapsule(
  request: CapsuleCreateRequest,
  simulateFailure = false,
): Promise<CapsuleCreateResponse> {
  return createMockCapsule(request, simulateFailure)
}

export async function getReceivedCapsules(
  demoUser: DemoUser,
): Promise<ReceivedCapsule[]> {
  const apiBaseUrl = import.meta.env.VITE_API_BASE_URL

  if (!apiBaseUrl) {
    throw new Error('API base URL is not configured.')
  }

  const response = await fetch(
    `${apiBaseUrl.replace(/\/$/, '')}/api/capsules`,
    {
      method: 'GET',
      headers: {
        'X-Demo-User': demoUser,
      },
    },
  )

  if (!response.ok) {
    const errorBody = (await response.json().catch(() => null)) as
      | ApiErrorResponse
      | null

    throw new Error(
      errorBody?.message || `Failed to load capsules (${response.status}).`,
    )
  }

  const capsules = (await response.json()) as ReceivedCapsule[]

  return capsules.map((capsule) => ({
    id: capsule.id,
    title: capsule.title,
    sender: capsule.sender,
    unlockDateTime: capsule.unlockDateTime,
    status: capsule.status,
  }))
}
