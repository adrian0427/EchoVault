import { fireEvent, render, screen } from '@testing-library/react'
import { describe, it, expect, vi } from 'vitest'
import Notifications from './Notifications'
import type { Notification } from '../api/capsuleTypes'

const sampleNotification: Notification = {
  recipientId: 'user2',
  notificationId: 'capsule-unlocked:capsule-1',
  capsuleId: 'capsule-1',
  senderId: 'user1',
  title: 'Birthday Surprise',
  eventType: 'CAPSULE_UNLOCKED',
  unlockDateTime: '2099-05-15T12:00:00.000Z',
  unlockedAt: '2099-05-15T12:00:02.000Z',
  message: 'Your time capsule is ready to open.',
  createdAt: '2099-05-15T12:00:03.000Z',
}

describe('Notifications', () => {
  it('displays notification details and allows selecting a notification', () => {
    const onSelect = vi.fn()

    render(
      <Notifications
        notifications={[sampleNotification]}
        isLoading={false}
        error=""
        onRetry={() => {}}
        onSelect={onSelect}
      />,
    )

    expect(screen.getByText('Birthday Surprise')).toBeInTheDocument()
    expect(screen.getByText('From: user1')).toBeInTheDocument()
    expect(
      screen.getByText(
        `Unlocked: ${new Date(sampleNotification.unlockedAt).toLocaleString()}`,
      ),
    ).toBeInTheDocument()
    expect(
      screen.getByText('Your time capsule is ready to open.'),
    ).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Open capsule' }))

    expect(onSelect).toHaveBeenCalledWith(sampleNotification)
  })

  it('displays an empty state when there are no notifications', () => {
    render(
      <Notifications
        notifications={[]}
        isLoading={false}
        error=""
        onRetry={() => {}}
        onSelect={() => {}}
      />,
    )

    expect(screen.getByText('No notifications yet')).toBeInTheDocument()
  })

  it('displays a loading state', () => {
    render(
      <Notifications
        notifications={[]}
        isLoading={true}
        error=""
        onRetry={() => {}}
        onSelect={() => {}}
      />,
    )

    expect(screen.getByText('Loading notifications...')).toBeInTheDocument()
  })

  it('displays an error and allows retrying', () => {
    const onRetry = vi.fn()

    render(
      <Notifications
        notifications={[]}
        isLoading={false}
        error="Unable to load notifications."
        onRetry={onRetry}
        onSelect={() => {}}
      />,
    )

    expect(
      screen.getByText('Unable to load notifications.'),
    ).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Try again' }))

    expect(onRetry).toHaveBeenCalledTimes(1)
  })
})
