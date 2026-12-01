import type {
  CapsuleCreateRequest,
  CapsuleCreateResponse,
} from './capsuleTypes'

import { createMockCapsule } from './mockCapsuleApi'

export async function createCapsule(
  request: CapsuleCreateRequest,
  simulateFailure = false,
): Promise<CapsuleCreateResponse> {
  return createMockCapsule(request, simulateFailure)
}