import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, it, expect, vi } from 'vitest'
import App from './App'

afterEach(() => {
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

  it('successfully creates a capsule using the mock API', async () => {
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

    await waitFor(
      () => {
        expect(screen.getByRole('status')).toHaveTextContent(
          'Capsule created successfully!',
        )
        expect(screen.getByRole('status')).toHaveTextContent('PENDING')
      },
      { timeout: 3000 },
    )
  })

  it('displays an API error when the mock API fails', async () => {
    const user = userEvent.setup()

    render(<App />)

    await user.type(screen.getByLabelText('Title'), 'Future message')
    await user.type(screen.getByLabelText('Message'), 'Hello from today!')
    await user.selectOptions(screen.getByLabelText('Recipient'), 'user2')

    fireEvent.change(screen.getByLabelText('Unlock date and time'), {
      target: { value: '2099-01-01T12:00' },
    })

    await user.click(
      screen.getByLabelText('Simulate API failure (testing only)'),
    )

    await user.click(screen.getByRole('button', { name: 'Create capsule' }))

    expect(
      screen.getByRole('button', { name: 'Creating capsule...' }),
    ).toBeInTheDocument()

    await waitFor(
      () => {
        expect(screen.getByRole('alert')).toHaveTextContent(
          'The server could not create your capsule. Please try again.',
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
