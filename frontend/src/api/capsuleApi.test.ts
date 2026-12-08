import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createCapsule, getReceivedCapsules } from './capsuleApi'

const request = {
  title: 'Future message', message: 'Private contents', recipient: 'user2',
  unlockDateTime: '2099-01-01T12:00:00.000Z',
}
const fetchMock = vi.fn()

beforeEach(() => {
  vi.stubEnv('VITE_API_BASE_URL', 'https://api.example.test/dev///')
  vi.stubGlobal('fetch', fetchMock)
  fetchMock.mockReset()
})
afterEach(() => {
  vi.unstubAllEnvs()
  vi.unstubAllGlobals()
})

describe('HTTP capsule adapter', () => {
  it.each(['PENDING', 'LOCKED', 'UNLOCKED'] as const)('accepts a 201 %s creation response', async (status) => {
    const response = { id: 'new-id', title: request.title, recipient: request.recipient, unlockDateTime: request.unlockDateTime, status }
    fetchMock.mockResolvedValue(new Response(JSON.stringify(response), { status: 201 }))
    await expect(createCapsule(request, 'user1')).resolves.toEqual(response)
    expect(fetchMock).toHaveBeenCalledExactlyOnceWith('https://api.example.test/dev/api/capsules', {
      method: 'POST', headers: { 'Content-Type': 'application/json', 'X-Demo-User': 'user1' },
      body: JSON.stringify(request),
    })
  })

  it('sends user2 as sender independently of recipient user1', async () => {
    fetchMock.mockResolvedValue(new Response('{}', { status: 201 }))
    await createCapsule({ ...request, recipient: 'user1' }, 'user2')
    expect(fetchMock).toHaveBeenCalledWith(expect.any(String), expect.objectContaining({
      headers: { 'Content-Type': 'application/json', 'X-Demo-User': 'user2' },
      body: JSON.stringify({ ...request, recipient: 'user1' }),
    }))
  })

  it.each([400, 503])('surfaces structured backend errors (%s) without retrying', async (status) => {
    fetchMock.mockResolvedValue(new Response(JSON.stringify({ code: 'VALIDATION_ERROR', message: 'Invalid unlock time' }), { status }))
    await expect(createCapsule(request, 'user1')).rejects.toThrow('Invalid unlock time')
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('handles non-JSON gateway errors', async () => {
    fetchMock.mockResolvedValue(new Response('Forbidden', { status: 403 }))
    await expect(createCapsule(request, 'user1')).rejects.toThrow('Failed to create capsule (403)')
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('handles uncertain network and unreadable response outcomes without retrying', async () => {
    fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'))
    await expect(createCapsule(request, 'user1')).rejects.toThrow('It may have been saved')
    expect(fetchMock).toHaveBeenCalledTimes(1)
    fetchMock.mockResolvedValueOnce(new Response('invalid', { status: 201 }))
    await expect(createCapsule(request, 'user1')).rejects.toThrow('may have been saved')
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it.each([undefined, '', '   ', '///'])('rejects missing API configuration (%s) before fetching', async (value) => {
    vi.stubEnv('VITE_API_BASE_URL', value)
    await expect(createCapsule(request, 'user1')).rejects.toThrow('VITE_API_BASE_URL')
    await expect(getReceivedCapsules('user2')).rejects.toThrow('VITE_API_BASE_URL')
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('retrieves only metadata, preserving every status', async () => {
    const capsules = ['PENDING', 'LOCKED', 'UNLOCKED'].map((status) => ({
      id: status, title: 'Title', sender: 'user1', unlockDateTime: request.unlockDateTime, status,
    }))
    fetchMock.mockResolvedValue(new Response(JSON.stringify(capsules.map((c) => ({ ...c, message: 'Private contents' })))))
    await expect(getReceivedCapsules('user2')).resolves.toEqual(capsules)
    expect(fetchMock).toHaveBeenCalledExactlyOnceWith('https://api.example.test/dev/api/capsules', {
      method: 'GET', headers: { 'X-Demo-User': 'user2' },
    })
  })

  it('handles an empty received list', async () => {
    fetchMock.mockResolvedValue(new Response('[]'))
    await expect(getReceivedCapsules('user1')).resolves.toEqual([])
  })

  it('surfaces GET storage errors and network failures separately', async () => {
    fetchMock.mockResolvedValueOnce(new Response(JSON.stringify({ code: 'STORAGE_UNAVAILABLE', message: 'Storage unavailable' }), { status: 503 }))
    await expect(getReceivedCapsules('user1')).rejects.toThrow('Storage unavailable')
    fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'))
    await expect(getReceivedCapsules('user1')).rejects.toThrow('network error')
  })
})
