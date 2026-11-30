import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, it, expect } from 'vitest'
import App from './App'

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
