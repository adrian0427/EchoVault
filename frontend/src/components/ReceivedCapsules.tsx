import type { ReceivedCapsule } from '../api/capsuleTypes'

type ReceivedCapsulesProps = {
  capsules: ReceivedCapsule[]
  isLoading: boolean
  error: string
  onRetry: () => void
}

function ReceivedCapsules({
  capsules,
  isLoading,
  error,
  onRetry,
}: ReceivedCapsulesProps) {
  if (isLoading) {
    return (
      <div
        role="status"
        className="rounded-xl bg-white p-8 text-center shadow-md"
      >
        <div className="mx-auto h-8 w-8 animate-spin rounded-full border-4 border-blue-200 border-t-blue-700" />
        <p className="mt-4 text-slate-600">Loading capsules...</p>
      </div>
    )
  }

  if (error) {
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

  if (capsules.length === 0) {
    return (
      <div className="rounded-xl bg-white p-8 text-center shadow-md">
        <h2 className="text-2xl font-semibold">No capsules yet</h2>
        <p className="mt-3 text-slate-600">
          Capsules sent to you will appear here.
        </p>
      </div>
    )
  }

  return (
    <div className="space-y-4">
      {capsules.map((capsule) => (
        <article
          key={capsule.id}
          className="rounded-xl bg-white p-6 shadow-md"
        >
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div>
              <h3 className="text-xl font-semibold">{capsule.title}</h3>
              <p className="mt-2 text-sm text-slate-600">
                From: {capsule.sender}
              </p>
              <p className="mt-1 text-sm text-slate-600">
                Unlocks: {new Date(capsule.unlockDateTime).toLocaleString()}
              </p>
            </div>

            <span className="rounded-full bg-amber-100 px-3 py-1 text-sm font-medium text-amber-800">
              {capsule.status === 'UNLOCKED'
                ? 'Unlocked'
                : capsule.status === 'LOCKED'
                  ? 'Locked'
                  : 'Pending'}
            </span>
          </div>
        </article>
      ))}
    </div>
  )
}

export default ReceivedCapsules
