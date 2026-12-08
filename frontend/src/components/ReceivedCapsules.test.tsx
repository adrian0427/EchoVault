import { render, screen } from '@testing-library/react'
import { describe, it, expect } from 'vitest'
import ReceivedCapsules from './ReceivedCapsules'

describe('Received capsules', () => {
  it.each(['PENDING', 'LOCKED', 'UNLOCKED'] as const)('displays %s metadata without exposing message contents', (status) => {
    const capsules = [
      {
        id: 'capsule-1',
        title: 'Birthday Surprise',
        sender: 'Alice',
        unlockDateTime: '2099-05-15T12:00:00.000Z',
        status,
        message: 'This is a secret birthday message.',
      },
      {
        id: 'capsule-2',
        title: 'Future Plans',
        sender: 'Bob',
        unlockDateTime: '2099-06-20T15:30:00.000Z',
        status,
        message: 'These are private future plans.',
      },
    ]

    render(
      <ReceivedCapsules
        capsules={capsules}
        isLoading={false}
        error=""
        onRetry={() => {}}
      />,
    )

    expect(screen.getByText('Birthday Surprise')).toBeInTheDocument()
    expect(screen.getByText('From: Alice')).toBeInTheDocument()
    expect(
      screen.getByText(
        `Unlocks: ${new Date(capsules[0].unlockDateTime).toLocaleString()}`,
      ),
    ).toBeInTheDocument()

    expect(screen.getByText('Future Plans')).toBeInTheDocument()
    expect(screen.getByText('From: Bob')).toBeInTheDocument()
    expect(
      screen.getByText(
        `Unlocks: ${new Date(capsules[1].unlockDateTime).toLocaleString()}`,
      ),
    ).toBeInTheDocument()

    expect(screen.getAllByText(status === 'PENDING' ? 'Pending' : status === 'LOCKED' ? 'Locked' : 'Unlocked')).toHaveLength(2)

    expect(
      screen.queryByText('This is a secret birthday message.'),
    ).not.toBeInTheDocument()
    expect(
      screen.queryByText('These are private future plans.'),
    ).not.toBeInTheDocument()
  })
})
