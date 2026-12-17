import { render, screen, fireEvent, waitFor, act } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, it, expect, vi } from 'vitest'
import App from './App'

beforeEach(() => vi.stubEnv('VITE_API_BASE_URL', 'https://api.example.test/dev'))
afterEach(() => { vi.unstubAllEnvs(); vi.unstubAllGlobals(); vi.restoreAllMocks() })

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
  await userEvent.selectOptions(screen.getByLabelText('Switch demo account'), 'user1')
  expect(screen.queryByRole('status')).not.toBeInTheDocument()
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

it.each(['success', 'failure'])('ignores stale GET %s after switching away and back', async (outcome) => {
  const pending = deferred<Response>()
  vi.stubGlobal('fetch', vi.fn().mockReturnValueOnce(pending.promise).mockImplementation(async () => new Response(JSON.stringify([
    { id: 'new', title: 'Current account', sender: 'user1', status: 'PENDING', unlockDateTime: '2099-01-01T12:00:00Z' },
  ]))))
  render(<App />)
  await userEvent.click(screen.getByRole('button', { name: 'Received Capsules' }))
  await userEvent.selectOptions(screen.getByLabelText('Switch demo account'), 'user2')
  await userEvent.selectOptions(screen.getByLabelText('Switch demo account'), 'user1')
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

it('clears every private draft field, validation error and creation result on account change', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({ message: 'Backend rejected draft' }), { status: 400 })))
  render(<App />)
  await userEvent.click(screen.getByRole('button', { name: 'Create capsule' }))
  expect(screen.getByText('Please enter a message.')).toBeInTheDocument()
  fireEvent.change(screen.getByLabelText('Title'), { target: { value: 'Private title' } })
  fireEvent.change(screen.getByLabelText('Message'), { target: { value: 'Private text' } })
  fireEvent.change(screen.getByLabelText('Recipient'), { target: { value: 'user1' } })
  fireEvent.change(screen.getByLabelText('Unlock date and time'), { target: { value: '2099-01-01T12:00' } })
  await userEvent.click(screen.getByRole('button', { name: 'Create capsule' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('Backend rejected draft')
  await userEvent.selectOptions(screen.getByLabelText('Switch demo account'), 'user2')
  for (const field of ['Title', 'Message', 'Recipient', 'Unlock date and time']) expect(screen.getByLabelText(field)).toHaveValue('')
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  expect(screen.queryByText(/Please enter/)).not.toBeInTheDocument()
})

it.each(['success', 'failure'])('ignores stale notifications %s after switching away and back', async (outcome) => {
  const pending = deferred<Response>()
  const current = { recipientId: 'user1', notificationId: 'new', capsuleId: 'new-id', senderId: 'user2', title: 'Current notification', eventType: 'CAPSULE_UNLOCKED', unlockDateTime: '2030-01-01T00:00:00Z', unlockedAt: '2030-01-01T00:00:01Z', message: 'Ready', createdAt: '2030-01-01T00:00:02Z' }
  vi.stubGlobal('fetch', vi.fn().mockReturnValueOnce(pending.promise).mockImplementation(async () => new Response(JSON.stringify([current]))))
  render(<App />)
  await userEvent.click(screen.getByRole('button', { name: 'Notifications' }))
  await userEvent.selectOptions(screen.getByLabelText('Switch demo account'), 'user2')
  await userEvent.selectOptions(screen.getByLabelText('Switch demo account'), 'user1')
  expect(await screen.findByText('Current notification')).toBeInTheDocument()
  await act(async () => {
    if (outcome === 'success') pending.resolve(new Response(JSON.stringify([{ ...current, title: 'Stale notification' }])))
    else pending.reject(new Error('Stale failure'))
  })
  expect(screen.queryByText('Stale notification')).not.toBeInTheDocument()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  expect(screen.getByText('Current notification')).toBeInTheDocument()
})

it('clears outstanding validation errors on account change', async () => {
  render(<App />)
  await userEvent.click(screen.getByRole('button', { name: 'Create capsule' }))
  expect(screen.getByText('Please enter a title.')).toBeInTheDocument()
  await userEvent.selectOptions(screen.getByLabelText('Switch demo account'), 'user2')
  expect(screen.queryByText('Please enter a title.')).not.toBeInTheDocument()
  expect(screen.queryByText('Please enter a message.')).not.toBeInTheDocument()
  expect(screen.queryByText('Please select a recipient.')).not.toBeInTheDocument()
  expect(screen.queryByText('Please select an unlock date and time.')).not.toBeInTheDocument()
})

it.each(['success', 'failure'])('ignores stale private detail %s after switching away and back', async (outcome) => {
  const pending = deferred<Response>()
  const notification = { recipientId: 'user1', notificationId: 'notice', capsuleId: 'capsule', senderId: 'user1', title: 'Notice', eventType: 'CAPSULE_UNLOCKED', unlockDateTime: '2030-01-01T00:00:00Z', unlockedAt: '2030-01-01T00:00:01Z', message: 'Ready', createdAt: '2030-01-01T00:00:02Z' }
  vi.stubGlobal('fetch', vi.fn().mockImplementation((url: string) => url.endsWith('/api/notifications') ? Promise.resolve(new Response(JSON.stringify([notification]))) : pending.promise))
  render(<App />)
  await userEvent.click(screen.getByRole('button', { name: 'Notifications' }))
  await userEvent.click(await screen.findByRole('button', { name: 'Open capsule' }))
  expect(screen.getByRole('status')).toHaveTextContent('Opening capsule')
  await userEvent.selectOptions(screen.getByLabelText('Switch demo account'), 'user2')
  await userEvent.selectOptions(screen.getByLabelText('Switch demo account'), 'user1')
  expect(await screen.findByText('Notice')).toBeInTheDocument()
  await act(async () => {
    if (outcome === 'success') pending.resolve(new Response(JSON.stringify({ id: 'capsule', title: 'Notice', message: 'PRIVATE_OLD_ACCOUNT', sender: 'user1', unlockDateTime: notification.unlockDateTime, unlockedAt: notification.unlockedAt, status: 'UNLOCKED' })))
    else pending.reject(new Error('Old private detail failed'))
  })
  expect(screen.queryByText('PRIVATE_OLD_ACCOUNT')).not.toBeInTheDocument()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  expect(screen.getByText('Notice')).toBeInTheDocument()
})
