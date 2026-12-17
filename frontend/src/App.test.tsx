import { render, screen, fireEvent, waitFor, act } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, it, expect, vi } from 'vitest'
import App from './App'

afterEach(() => {
  vi.useRealTimers()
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


  it('successfully creates a capsule using the API', async () => {
    const user = userEvent.setup()

    vi.stubEnv('VITE_API_BASE_URL', 'https://api.example.test/dev')

    const fetchMock = vi.fn().mockImplementation(
      async (_url: string, options?: RequestInit) => {
        if (options?.method === 'POST') {
          return {
            ok: true,
            status: 201,
            json: async () => ({
              id: 'capsule-123',
              title: 'Future message',
              recipient: 'user1',
              unlockDateTime: '2099-01-01T12:00:00.000Z',
              status: 'PENDING',
            }),
          }
        }

        return {
          ok: true,
          status: 200,
          json: async () => [],
        }
      },
    )

    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    await user.type(screen.getByLabelText('Title'), 'Future message')
    await user.type(screen.getByLabelText('Message'), 'Hello from today!')
    await user.selectOptions(screen.getByLabelText('Recipient'), 'user1')

    fireEvent.change(screen.getByLabelText('Unlock date and time'), {
      target: { value: '2099-01-01T12:00' },
    })

    await user.click(screen.getByRole('button', { name: 'Create capsule' }))

    await waitFor(() => {
      expect(screen.getByRole('status')).toHaveTextContent(
        'Capsule created successfully!',
      )
      expect(screen.getByRole('status')).toHaveTextContent('PENDING')
    })

    expect(fetchMock).toHaveBeenCalledWith(
      'https://api.example.test/dev/api/capsules',
      expect.objectContaining({
        method: 'POST',
        headers: expect.objectContaining({
          'X-Demo-User': 'user1',
        }),
      }),
    )
  })

  it('displays an API error when capsule creation fails', async () => {
    const user = userEvent.setup()

    vi.stubEnv('VITE_API_BASE_URL', 'https://api.example.test/dev')

    const fetchMock = vi.fn().mockImplementation(
      async (_url: string, options?: RequestInit) => {
        if (options?.method === 'POST') {
          return {
            ok: false,
            status: 400,
            json: async () => ({
              message:
                'The server could not create your capsule. Please try again.',
            }),
          }
        }

        return {
          ok: true,
          status: 200,
          json: async () => [],
        }
      },
    )

    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    await user.type(screen.getByLabelText('Title'), 'Future message')
    await user.type(screen.getByLabelText('Message'), 'Hello from today!')
    await user.selectOptions(screen.getByLabelText('Recipient'), 'user2')

    fireEvent.change(screen.getByLabelText('Unlock date and time'), {
      target: { value: '2099-01-01T12:00' },
    })

    await user.click(screen.getByRole('button', { name: 'Create capsule' }))

    await waitFor(() => {
      expect(screen.getByRole('alert')).toHaveTextContent(
        'The server could not create your capsule. Please try again.',
      )
    })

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

    it('fetches the correct notifications when switching demo users', async () => {
    const user = userEvent.setup()

    const user1Notification = {
      recipientId: 'user1',
      notificationId: 'capsule-unlocked:capsule-1',
      capsuleId: 'capsule-1',
      senderId: 'user2',
      title: 'User 1 Notification',
      eventType: 'CAPSULE_UNLOCKED',
      unlockDateTime: '2099-01-01T12:00:00.000Z',
      unlockedAt: '2099-01-01T12:00:02.000Z',
      message: 'Your time capsule is ready to open.',
      createdAt: '2099-01-01T12:00:03.000Z',
    }

    const user2Notification = {
      ...user1Notification,
      recipientId: 'user2',
      notificationId: 'capsule-unlocked:capsule-2',
      capsuleId: 'capsule-2',
      title: 'User 2 Notification',
    }

    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce({
        ok: true,
        json: async () => [user1Notification],
      })
      .mockResolvedValueOnce({
        ok: true,
        json: async () => [user2Notification],
      })

    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    await user.click(screen.getByRole('button', { name: 'Notifications' }))

    await waitFor(() => {
      expect(screen.getByText('User 1 Notification')).toBeInTheDocument()
    })

    expect(fetchMock).toHaveBeenNthCalledWith(
      1,
      expect.stringContaining('/api/notifications'),
      expect.objectContaining({
        headers: { 'X-Demo-User': 'user1' },
      }),
    )

    await user.selectOptions(
      screen.getByLabelText('Switch demo account'),
      'user2',
    )

    await waitFor(() => {
      expect(screen.getByText('User 2 Notification')).toBeInTheDocument()
    })

    expect(screen.queryByText('User 1 Notification')).not.toBeInTheDocument()

    expect(fetchMock).toHaveBeenNthCalledWith(
      2,
      expect.stringContaining('/api/notifications'),
      expect.objectContaining({
        headers: { 'X-Demo-User': 'user2' },
      }),
    )
  })

  it('automatically refreshes notifications every 10 seconds and stops when leaving the page', async () => {
    let refreshCallback: (() => void) | undefined

    const originalSetInterval = window.setInterval.bind(window)

    const setIntervalSpy = vi
      .spyOn(window, 'setInterval')
      .mockImplementation((handler, timeout) => {
        if (timeout === 10000) {
          refreshCallback = handler as () => void
          return 123
        }

        return originalSetInterval(handler, timeout)
      })

    const clearIntervalSpy = vi.spyOn(window, 'clearInterval')

    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      json: async () => [],
    })

    vi.stubGlobal('fetch', fetchMock)

    const { unmount } = render(<App />)

    fireEvent.click(screen.getByRole('button', { name: 'Notifications' }))

    await waitFor(() => {
      expect(fetchMock).toHaveBeenCalledTimes(1)
    })

    expect(setIntervalSpy).toHaveBeenCalledWith(
      expect.any(Function),
      10000,
    )

    expect(refreshCallback).toBeDefined()

    await act(async () => {
      refreshCallback?.()
    })

    await waitFor(() => {
      expect(fetchMock).toHaveBeenCalledTimes(2)
    })

    unmount()

    expect(clearIntervalSpy).toHaveBeenCalledWith(123)
  })
})

describe('Opening unlocked capsules', () => {
  const notification = {
    recipientId: 'user1',
    notificationId: 'capsule-unlocked:capsule-1',
    capsuleId: 'capsule-1',
    senderId: 'user2',
    title: 'Graduation Letter',
    eventType: 'CAPSULE_UNLOCKED',
    unlockDateTime: '2026-12-17T18:00:00Z',
    unlockedAt: '2026-12-17T18:00:30Z',
    message: 'Your time capsule is ready to open.',
    createdAt: '2026-12-17T18:00:30Z',
  }

  const capsuleDetail = {
    id: 'capsule-1',
    title: 'Graduation Letter',
    message: 'Congratulations on graduating!',
    sender: 'user2',
    unlockDateTime: '2026-12-17T18:00:00Z',
    unlockedAt: '2026-12-17T18:00:30Z',
    status: 'UNLOCKED',
  }

  it('opens an unlocked capsule and displays its full contents', async () => {
    const user = userEvent.setup()

    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce({
        ok: true,
        json: async () => [notification],
      })
      .mockResolvedValueOnce({
        ok: true,
        json: async () => capsuleDetail,
      })

    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    await user.click(screen.getByRole('button', { name: 'Notifications' }))

    await user.click(
      await screen.findByRole('button', { name: 'Open capsule' }),
    )

    expect(
      await screen.findByText('Congratulations on graduating!'),
    ).toBeInTheDocument()

    expect(screen.getByText('From: user2')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Graduation Letter' })).toBeInTheDocument()

    expect(fetchMock).toHaveBeenNthCalledWith(
      2,
      expect.stringContaining('/api/capsules/capsule-1'),
      expect.objectContaining({
        headers: { 'X-Demo-User': 'user1' },
      }),
    )
  })

  it('does not display a private message when the capsule is locked', async () => {
    const user = userEvent.setup()

    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce({
        ok: true,
        json: async () => [notification],
      })
      .mockResolvedValueOnce({
        ok: false,
        status: 403,
        json: async () => ({
          code: 'CAPSULE_LOCKED',
          message: 'This capsule is not available to open yet.',
        }),
      })

    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    await user.click(screen.getByRole('button', { name: 'Notifications' }))

    await user.click(
      await screen.findByRole('button', { name: 'Open capsule' }),
    )

    expect(
      await screen.findByRole('alert'),
    ).toHaveTextContent('This capsule is not available to open yet.')

    expect(
      screen.queryByText('Congratulations on graduating!'),
    ).not.toBeInTheDocument()
  })

  it('clears the selected capsule when switching demo accounts', async () => {
    const user = userEvent.setup()

    const user2Notification = {
      ...notification,
      recipientId: 'user2',
      notificationId: 'capsule-unlocked:capsule-2',
      capsuleId: 'capsule-2',
      title: 'User 2 Notification',
    }

    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce({
        ok: true,
        json: async () => [notification],
      })
      .mockResolvedValueOnce({
        ok: true,
        json: async () => capsuleDetail,
      })
      .mockResolvedValueOnce({
        ok: true,
        json: async () => [user2Notification],
      })

    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    await user.click(screen.getByRole('button', { name: 'Notifications' }))

    await user.click(
      await screen.findByRole('button', { name: 'Open capsule' }),
    )

    expect(
      await screen.findByText('Congratulations on graduating!'),
    ).toBeInTheDocument()

    await user.selectOptions(
      screen.getByLabelText('Switch demo account'),
      'user2',
    )

    expect(
      screen.queryByText('Congratulations on graduating!'),
    ).not.toBeInTheDocument()

    expect(
      await screen.findByText('User 2 Notification'),
    ).toBeInTheDocument()
  })
})

describe('Capsule detail loading and error states', () => {
  const notification = {
    recipientId: 'user1',
    notificationId: 'capsule-unlocked:capsule-1',
    capsuleId: 'capsule-1',
    senderId: 'user2',
    title: 'Graduation Letter',
    eventType: 'CAPSULE_UNLOCKED',
    unlockDateTime: '2026-12-17T18:00:00Z',
    unlockedAt: '2026-12-17T18:00:30Z',
    message: 'Your time capsule is ready to open.',
    createdAt: '2026-12-17T18:00:30Z',
  }

  const capsuleDetail = {
    id: 'capsule-1',
    title: 'Graduation Letter',
    message: 'Congratulations on graduating!',
    sender: 'user2',
    unlockDateTime: '2026-12-17T18:00:00Z',
    unlockedAt: '2026-12-17T18:00:30Z',
    status: 'UNLOCKED',
  }

  it('displays a loading indicator while capsule details are being fetched', async () => {
    const user = userEvent.setup()

    const pendingResponse = {
      ok: true,
      json: async () => capsuleDetail,
    }

    let resolveCapsule!: (response: typeof pendingResponse) => void

    const pendingCapsuleRequest = new Promise<typeof pendingResponse>(
      (resolve) => {
        resolveCapsule = resolve
      },
    )

    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce({
        ok: true,
        json: async () => [notification],
      })
      .mockImplementationOnce(() => pendingCapsuleRequest)

    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    await user.click(screen.getByRole('button', { name: 'Notifications' }))

    await user.click(
      await screen.findByRole('button', { name: 'Open capsule' }),
    )

    expect(screen.getByRole('status')).toHaveTextContent('Opening capsule...')

    await act(async () => {
      resolveCapsule(pendingResponse)
    })

    expect(
      await screen.findByText('Congratulations on graduating!'),
    ).toBeInTheDocument()
  })

  it('displays a retrieval error and allows the user to retry', async () => {
    const user = userEvent.setup()

    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce({
        ok: true,
        json: async () => [notification],
      })
      .mockResolvedValueOnce({
        ok: false,
        status: 500,
        json: async () => ({
          code: 'INTERNAL_ERROR',
          message: 'Unable to retrieve capsule details.',
        }),
      })
      .mockResolvedValueOnce({
        ok: true,
        json: async () => capsuleDetail,
      })

    vi.stubGlobal('fetch', fetchMock)

    render(<App />)

    await user.click(screen.getByRole('button', { name: 'Notifications' }))

    await user.click(
      await screen.findByRole('button', { name: 'Open capsule' }),
    )

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Unable to retrieve capsule details.',
    )

    expect(
      screen.getByRole('button', { name: 'Try again' }),
    ).toBeInTheDocument()

    expect(
      screen.getByRole('button', { name: 'Back to notifications' }),
    ).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Try again' }))

    expect(
      await screen.findByText('Congratulations on graduating!'),
    ).toBeInTheDocument()

    expect(fetchMock).toHaveBeenCalledTimes(3)
  })
})
