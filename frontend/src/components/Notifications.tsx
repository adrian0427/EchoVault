import type { Notification } from '../api/capsuleTypes'

type NotificationsProps = {
  notifications: Notification[]
  isLoading: boolean
  error: string
  onRetry: () => void
  onSelect: (notification: Notification) => void
}

function Notifications({
  notifications,
  isLoading,
  error,
  onRetry,
  onSelect,
}: NotificationsProps) {
  if (isLoading) {
    return (
      <div
        role="status"
        className="rounded-xl bg-white p-8 text-center shadow-md"
      >
        <div className="mx-auto h-8 w-8 animate-spin rounded-full border-4 border-blue-200 border-t-blue-700" />
        <p className="mt-4 text-slate-600">Loading notifications...</p>
      </div>
    )
  }

  if (error && notifications.length === 0) {
    return (
      <div className="rounded-xl bg-white p-8 text-center shadow-md">
        <p role="alert" className="text-red-700">
          {error}
        </p>
        <button
          type="button"
          onClick={onRetry}
          className="mt-4 rounded-lg bg-blue-700 px-5 py-2 font-medium text-white hover:bg-blue-800"
        >
          Try again
        </button>
      </div>
    )
  }

  if (notifications.length === 0) {
    return (
      <div className="rounded-xl bg-white p-8 text-center shadow-md">
        <h2 className="text-2xl font-semibold">No notifications yet</h2>
        <p className="mt-3 text-slate-600">
          Notifications will appear here when capsules are unlocked for you.
        </p>
      </div>
    )
  }

  return (
    <div className="space-y-4">
      {error && (
        <div className="rounded-lg bg-red-50 p-3 text-sm text-red-700">
          <p role="alert">{error}</p>
          <button
            type="button"
            onClick={onRetry}
            className="mt-2 font-semibold underline"
          >
            Try again
          </button>
        </div>
      )}
      {notifications.map((notification) => (
        <article
          key={notification.notificationId}
          className="rounded-xl bg-white p-6 shadow-md"
        >
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div>
              <h3 className="text-xl font-semibold">{notification.title}</h3>
              <p className="mt-2 text-sm text-slate-600">
                From: {notification.senderId}
              </p>
              <p className="mt-1 text-sm text-slate-600">
                Unlocked: {new Date(notification.unlockedAt).toLocaleString()}
              </p>
              <p className="mt-3 text-slate-700">{notification.message}</p>
            </div>

            <button
              type="button"
              onClick={() => onSelect(notification)}
              className="rounded-lg bg-blue-700 px-5 py-2 font-medium text-white hover:bg-blue-800"
            >
              Open capsule
            </button>
          </div>
        </article>
      ))}
    </div>
  )
}

export default Notifications