import type {
  CapsuleCreateRequest,
  CapsuleCreateResponse,
} from './capsuleTypes'

export async function createMockCapsule(
  request: CapsuleCreateRequest,
  simulateFailure = false,
): Promise<CapsuleCreateResponse> {
  // Simulate the time it takes to contact a backend.
  await new Promise((resolve) => setTimeout(resolve, 1000))

  // Simulate a server error when requested.
  if (simulateFailure) {
    throw new Error(
      'The server could not create your capsule. Please try again.',
    )
  }

  // Simulate a successful response.
  return {
    id: crypto.randomUUID(),
    title: request.title,
    recipient: request.recipient,
    unlockDateTime: request.unlockDateTime,
    status: 'PENDING',
  }
}