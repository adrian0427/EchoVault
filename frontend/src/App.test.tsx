import { render, screen, fireEvent, waitFor, act } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, afterEach, describe, it, expect, vi } from 'vitest'
import App from './App'

beforeEach(() => {
  vi.stubEnv('VITE_API_BASE_URL', 'https://api.example.test/dev')
  vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new Error('Unexpected fetch')))
})

afterEach(() => {
  vi.unstubAllEnvs()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

describe('Capsule creation form', () => {
  it('displays errors when required fields are empty', async () => {
    const user = userEvent.setup()

    render(<App />)

    await user.click(screen.getByRole('button', { name: 'Create capsule' }))

    expect(screen.getByText('Please enter a title.')).toBeInTheDocument()
    expect(screen.getByText('Please enter a message.')).toBeInTheDocument()
    expect(screen.getByText('Please select a recipient.')).toBeInTheDocument()
    expect(
      screen.getByText('Please select an unlock date and time.'),
    ).toBeInTheDocument()
  })

  it('rejects an unlock date in the past', async () => {
    const user = userEvent.setup()

    render(<App />)

    await user.type(screen.getByLabelText('Title'), 'Test capsule')
    await user.type(screen.getByLabelText('Message'), 'Hello future!')
    await user.selectOptions(screen.getByLabelText('Recipient'), 'user1')

    fireEvent.change(screen.getByLabelText('Unlock date and time'), {
      target: { value: '2000-01-01T12:00' },
    })

    await user.click(screen.getByRole('button', { name: 'Create capsule' }))

    expect(
      screen.getByText('Unlock date and time must be in the future.'),
    ).toBeInTheDocument()
  })

  it.each(['PENDING', 'LOCKED', 'UNLOCKED'])('shows actual backend success with status %s', async (status) => {
    const pending = deferred<Response>()
    const fetchMock = vi.fn().mockReturnValue(pending.promise)
    vi.stubGlobal('fetch', fetchMock)
    const user = userEvent.setup()

    render(<App />)

    await user.type(screen.getByLabelText('Title'), 'Future message')
    await user.type(screen.getByLabelText('Message'), 'Hello from today!')
    await user.selectOptions(screen.getByLabelText('Recipient'), 'user1')

    fireEvent.change(screen.getByLabelText('Unlock date and time'), {
      target: { value: '2099-01-01T12:00' },
    })

    await user.click(screen.getByRole('button', { name: 'Create capsule' }))

    expect(
      screen.getByRole('button', { name: 'Creating capsule...' }),
    ).toBeInTheDocument()

    expect(screen.queryByRole('status')).not.toBeInTheDocument()
    await act(async () => pending.resolve(new Response(JSON.stringify({ id: 'backend-id', status }), { status: 201 })))
    expect(fetchMock).toHaveBeenCalledWith('https://api.example.test/dev/api/capsules', expect.objectContaining({
      headers: { 'Content-Type': 'application/json', 'X-Demo-User': 'user1' },
    }))
    await waitFor(
      () => {
        expect(screen.getByRole('status')).toHaveTextContent(
          'Capsule created successfully!',
        )
        expect(screen.getByRole('status')).toHaveTextContent(status)
        expect(screen.getByRole('status')).toHaveTextContent('backend-id')
      },
      { timeout: 3000 },
    )
  })

  it('displays a backend error and preserves the draft', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({ code: 'VALIDATION_ERROR', message: 'Invalid unlock time' }), { status: 400 })))
    const user = userEvent.setup()

    render(<App />)

    await user.type(screen.getByLabelText('Title'), 'Future message')
    await user.type(screen.getByLabelText('Message'), 'Hello from today!')
    await user.selectOptions(screen.getByLabelText('Recipient'), 'user2')

    fireEvent.change(screen.getByLabelText('Unlock date and time'), {
      target: { value: '2099-01-01T12:00' },
    })

    await user.click(screen.getByRole('button', { name: 'Create capsule' }))

    await waitFor(
      () => {
        expect(screen.getByRole('alert')).toHaveTextContent(
          'Invalid unlock time',
        )
      },
      { timeout: 3000 },
    )

    expect(screen.getByLabelText('Title')).toHaveValue('Future message')
  })
})

describe('Demo account switching', () => {
  it('fetches the correct capsules when switching demo users', async () => {
    const user = userEvent.setup()

    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce({
        ok: true,
        json: async () => [
          {
            id: 'capsule-1',
            title: 'User 1 Capsule',
            sender: 'Demo User 2',
            unlockDateTime: '2099-01-01T12:00:00.000Z',
            status: 'LOCKED',
          },
        ],
      })
      .mockResolvedValueOnce({
        ok: true,
        json: async () => [
          {
            id: 'capsule-2',
            title: 'User 2 Capsule',
            sender: 'Demo User 1',
            unlockDateTime: '2099-02-01T12:00:00.000Z',
            status: 'LOCKED',
          },
        ],
      })

    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    await user.click(screen.getByRole('button', { name: 'Received Capsules' }))

    await waitFor(() => {
      expect(screen.getByText('User 1 Capsule')).toBeInTheDocument()
    })

    expect(fetchMock).toHaveBeenNthCalledWith(
      1,
      expect.stringContaining('/api/capsules'),
      expect.objectContaining({
        headers: { 'X-Demo-User': 'user1' },
      }),
    )

    await user.selectOptions(screen.getByLabelText('Switch demo account'), 'user2')

    await waitFor(() => {
      expect(screen.getByText('User 2 Capsule')).toBeInTheDocument()
    })

    expect(screen.queryByText('User 1 Capsule')).not.toBeInTheDocument()

    expect(fetchMock).toHaveBeenNthCalledWith(
      2,
      expect.stringContaining('/api/capsules'),
      expect.objectContaining({
        headers: { 'X-Demo-User': 'user2' },
      }),
    )

    expect(screen.getByText('Active: Demo User 2')).toBeInTheDocument()
  })
})

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason: Error) => void
  const promise = new Promise<T>((res, rej) => { resolve = res; reject = rej })
  return { promise, resolve, reject }
}

async function fillAndSubmit() {
  fireEvent.change(screen.getByLabelText('Title'), { target: { value: 'Draft' } })
  fireEvent.change(screen.getByLabelText('Message'), { target: { value: 'Private draft' } })
  fireEvent.change(screen.getByLabelText('Recipient'), { target: { value: 'user1' } })
  fireEvent.change(screen.getByLabelText('Unlock date and time'), { target: { value: '2099-01-01T12:00' } })
  await userEvent.click(screen.getByRole('button', { name: 'Create capsule' }))
}

it('creates as selected user2 while recipient remains user1', async () => {
  const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify({ id: 'user2-created', status: 'LOCKED' }), { status: 201 }))
  vi.stubGlobal('fetch', fetchMock)
  render(<App />)
  await userEvent.selectOptions(screen.getByLabelText('Switch demo account'), 'user2')
  await fillAndSubmit()
  expect(fetchMock).toHaveBeenCalledWith(expect.any(String), expect.objectContaining({
    headers: { 'Content-Type': 'application/json', 'X-Demo-User': 'user2' },
    body: expect.stringContaining('"recipient":"user1"'),
  }))
  expect(await screen.findByRole('status')).toHaveTextContent('user2-created')
})

it.each(['success', 'failure'])('ignores stale POST %s after switching away and back', async (outcome) => {
  const pending = deferred<Response>()
  vi.stubGlobal('fetch', vi.fn().mockReturnValue(pending.promise))
  render(<App />)
  await fillAndSubmit()
  await userEvent.selectOptions(screen.getByLabelText('Switch demo account'), 'user2')
  await userEvent.selectOptions(screen.getByLabelText('Switch demo account'), 'user1')
  expect(screen.getByLabelText('Message')).toHaveValue('')
  await act(async () => {
    if (outcome === 'success') pending.resolve(new Response(JSON.stringify({ id: 'old-account', status: 'PENDING' }), { status: 201 }))
    else pending.reject(new Error('Old account error'))
  })
  expect(screen.queryByRole('status')).not.toBeInTheDocument()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})

it.each(['success', 'failure'])('ignores stale GET %s after switching accounts', async (outcome) => {
  const pending = deferred<Response>()
  vi.stubGlobal('fetch', vi.fn().mockReturnValueOnce(pending.promise).mockResolvedValueOnce(new Response(JSON.stringify([
    { id: 'new', title: 'Current account', sender: 'user1', status: 'PENDING', unlockDateTime: '2099-01-01T12:00:00Z' },
  ]))))
  render(<App />)
  await userEvent.click(screen.getByRole('button', { name: 'Received Capsules' }))
  await userEvent.selectOptions(screen.getByLabelText('Switch demo account'), 'user2')
  expect(await screen.findByText('Current account')).toBeInTheDocument()
  await act(async () => {
    if (outcome === 'success') pending.resolve(new Response(JSON.stringify([
      { id: 'old', title: 'Stale account', sender: 'user2', status: 'LOCKED', unlockDateTime: '2099-01-01T12:00:00Z' },
    ])))
    else pending.reject(new Error('Stale error'))
  })
  expect(screen.getByText('Current account')).toBeInTheDocument()
  expect(screen.queryByText('Stale account')).not.toBeInTheDocument()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})

it('clears previously loaded data while the new account request is pending or fails', async () => {
  const pending = deferred<Response>()
  vi.stubGlobal('fetch', vi.fn().mockResolvedValueOnce(new Response(JSON.stringify([
    { id: 'old', title: 'Previous account', sender: 'user2', status: 'LOCKED', unlockDateTime: '2099-01-01T12:00:00Z' },
  ]))).mockReturnValueOnce(pending.promise))
  render(<App />)
  await userEvent.click(screen.getByRole('button', { name: 'Received Capsules' }))
  expect(await screen.findByText('Previous account')).toBeInTheDocument()
  await userEvent.selectOptions(screen.getByLabelText('Switch demo account'), 'user2')
  expect(screen.queryByText('Previous account')).not.toBeInTheDocument()
  expect(screen.getByRole('status')).toHaveTextContent('Loading capsules')
  await act(async () => pending.reject(new Error('Access denied')))
  expect(screen.getByRole('alert')).toHaveTextContent('network error')
  expect(screen.queryByText('Previous account')).not.toBeInTheDocument()
})

it('shows missing configuration without sending a request', async () => {
  vi.stubEnv('VITE_API_BASE_URL', '')
  const fetchMock = vi.fn()
  vi.stubGlobal('fetch', fetchMock)
  render(<App />)
  await fillAndSubmit()
  expect(screen.getByRole('alert')).toHaveTextContent('Set VITE_API_BASE_URL')
  expect(screen.queryByRole('status')).not.toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: 'Received Capsules' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('Set VITE_API_BASE_URL')
  expect(fetchMock).not.toHaveBeenCalled()
})
