import type { CapsuleDetail as CapsuleDetailType } from '../api/capsuleTypes'

type CapsuleDetailProps = {
  capsule: CapsuleDetailType | null
  isLoading: boolean
  error: string
  onBack: () => void
  onRetry: () => void
}

function CapsuleDetail({
  capsule,
  isLoading,
  error,
  onBack,
  onRetry,
}: CapsuleDetailProps) {
  if (isLoading) {
    return (
      <div role="status" className="rounded-xl bg-white p-8 text-center shadow-md">
        <div className="mx-auto h-8 w-8 animate-spin rounded-full border-4 border-blue-200 border-t-blue-700" />
        <p className="mt-4 text-slate-600">Opening capsule...</p>
      </div>
    )
  }

  if (error) {
    return (
      <div className="rounded-xl bg-white p-8 text-center shadow-md">
        <p role="alert" className="text-red-700">{error}</p>
        <div className="mt-4 flex justify-center gap-3">
          <button
            type="button"
            onClick={onRetry}
            className="rounded-lg bg-blue-700 px-5 py-2 font-medium text-white hover:bg-blue-800"
          >
            Try again
          </button>
          <button
            type="button"
            onClick={onBack}
            className="rounded-lg bg-slate-200 px-5 py-2 font-medium text-slate-700 hover:bg-slate-300"
          >
            Back to notifications
          </button>
        </div>
      </div>
    )
  }

  if (!capsule || capsule.status !== 'UNLOCKED') {
    return (
      <div className="rounded-xl bg-white p-8 text-center shadow-md">
        <p className="text-slate-700">This capsule is not available to open yet.</p>
        <button
          type="button"
          onClick={onBack}
          className="mt-4 rounded-lg bg-slate-200 px-5 py-2 font-medium text-slate-700 hover:bg-slate-300"
        >
          Back to notifications
        </button>
      </div>
    )
  }

  return (
    <article className="rounded-xl bg-white p-8 shadow-md">
      <button
        type="button"
        onClick={onBack}
        className="mb-6 font-medium text-blue-700 hover:underline"
      >
        ← Back to notifications
      </button>

      <h2 className="text-2xl font-bold">{capsule.title}</h2>

      <div className="mt-3 space-y-1 text-sm text-slate-600">
        <p>From: {capsule.sender}</p>
        <p>Unlock date: {new Date(capsule.unlockDateTime).toLocaleString()}</p>
        <p>Unlocked: {new Date(capsule.unlockedAt).toLocaleString()}</p>
      </div>

      <div className="mt-6 whitespace-pre-wrap rounded-lg bg-slate-50 p-5 text-slate-800">
        {capsule.message}
      </div>
    </article>
  )
}

export default CapsuleDetail
