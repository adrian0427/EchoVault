import type {
  DemoUser,
  CapsuleCreateRequest,
  CapsuleCreateResponse,
  CapsuleDetail,
  Notification,
  ReceivedCapsule,
} from './capsuleTypes'

type ApiErrorResponse = {
  code?: string
  message?: string
}

function capsuleEndpoint(): string {
  const apiBaseUrl = import.meta.env.VITE_API_BASE_URL?.trim().replace(/\/+$/, '')

  if (!apiBaseUrl) {
    throw new Error(
      'API base URL is not configured. Set VITE_API_BASE_URL in frontend/.env.local and restart Vite.',
    )
  }

  return `${apiBaseUrl}/api/capsules`
}

function apiBaseEndpoint(): string {
  return capsuleEndpoint().replace(/\/api\/capsules$/, '')
}

export async function createCapsule(
  request: CapsuleCreateRequest,
  demoUser: DemoUser,
): Promise<CapsuleCreateResponse> {
  const endpoint = capsuleEndpoint()
  let response: Response

  try {
    response = await fetch(endpoint, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-Demo-User': demoUser,
      },
      body: JSON.stringify(request),
    })
  } catch {
    throw new Error(
      'Unable to confirm capsule creation due to a network error. It may have been saved. Check before submitting again.',
    )
  }

  await checkResponse(response, 'Failed to create capsule')

  try {
    return (await response.json()) as CapsuleCreateResponse
  } catch {
    throw new Error(
      'Unable to read the creation response. The capsule may have been saved. Check before submitting again.',
    )
  }
}

export async function getReceivedCapsules(
  demoUser: DemoUser,
): Promise<ReceivedCapsule[]> {
  const endpoint = capsuleEndpoint()
  let response: Response

  try {
    response = await fetch(endpoint, {
      method: 'GET',
      headers: { 'X-Demo-User': demoUser },
    })
  } catch {
    throw new Error(
      'Unable to load capsules due to a network error. Check connectivity and API access.',
    )
  }

  await checkResponse(response, 'Failed to load capsules')

  const capsules = (await response.json()) as ReceivedCapsule[]

  return capsules.map((capsule) => ({
    id: capsule.id,
    title: capsule.title,
    sender: capsule.sender,
    unlockDateTime: capsule.unlockDateTime,
    status: capsule.status,
  }))
}

export async function getNotifications(
  demoUser: DemoUser,
): Promise<Notification[]> {
  const endpoint = `${apiBaseEndpoint()}/api/notifications`
  let response: Response

  try {
    response = await fetch(endpoint, {
      method: 'GET',
      headers: { 'X-Demo-User': demoUser },
    })
  } catch {
    throw new Error(
      'Unable to load notifications due to a network error. Check connectivity and API access.',
    )
  }

  await checkResponse(response, 'Failed to load notifications')

  const notifications = (await response.json()) as Notification[]

  return notifications.map((notification) => ({
    recipientId: notification.recipientId,
    notificationId: notification.notificationId,
    capsuleId: notification.capsuleId,
    senderId: notification.senderId,
    title: notification.title,
    eventType: notification.eventType,
    unlockDateTime: notification.unlockDateTime,
    unlockedAt: notification.unlockedAt,
    message: notification.message,
    createdAt: notification.createdAt,
  }))
}

export async function getCapsuleById(
  capsuleId: string,
  demoUser: DemoUser,
): Promise<CapsuleDetail> {
  const endpoint = `${capsuleEndpoint()}/${encodeURIComponent(capsuleId)}`
  let response: Response

  try {
    response = await fetch(endpoint, {
      method: 'GET',
      headers: { 'X-Demo-User': demoUser },
    })
  } catch {
    throw new Error(
      'Unable to open capsule due to a network error. Check connectivity and API access.',
    )
  }

  await checkResponse(response, 'Failed to open capsule')

  const capsule = (await response.json()) as CapsuleDetail

  if (capsule.status !== 'UNLOCKED') {
    throw new Error('This capsule is not available to open yet.')
  }

  return capsule
}

async function checkResponse(
  response: Response,
  fallback: string,
): Promise<void> {
  if (!response.ok) {
    const errorBody = (await response.json().catch(() => null)) as
      | ApiErrorResponse
      | null

    throw new Error(
      errorBody?.message || `${fallback} (${response.status}).`,
    )
  }
}
