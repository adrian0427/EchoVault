import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { createCapsule, getReceivedCapsules } from './api/capsuleApi'
import type {
  CapsuleCreateRequest,
  DemoUser,
  ReceivedCapsule,
} from './api/capsuleTypes'
import ReceivedCapsules from './components/ReceivedCapsules'

type FormErrors = {
  title: string
  message: string
  recipient: string
  unlockDateTime: string
}

function getLocalDateTime() {
  const now = new Date()
  const offset = now.getTimezoneOffset()
  const localTime = new Date(now.getTime() - offset * 60 * 1000)

  return localTime.toISOString().slice(0, 16)
}

function App() {
  const [title, setTitle] = useState('')
  const [message, setMessage] = useState('')
  const [recipient, setRecipient] = useState('')
  const [unlockDateTime, setUnlockDateTime] = useState('')

  const [errors, setErrors] = useState<FormErrors>({
    title: '',
    message: '',
    recipient: '',
    unlockDateTime: '',
  })

  const [successMessage, setSuccessMessage] = useState('')
  const [apiError, setApiError] = useState('')
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [activeView, setActiveView] = useState<'create' | 'received'>('create')
  const [activeDemoUser, setActiveDemoUser] = useState<DemoUser>('user1')
  const [receivedCapsules, setReceivedCapsules] = useState<ReceivedCapsule[]>([])
  const [isLoadingCapsules, setIsLoadingCapsules] = useState(false)
  const [capsuleLoadError, setCapsuleLoadError] = useState('')
  const [refreshKey, setRefreshKey] = useState(0)

  // A user1 → user2 → user1 switch still invalidates earlier POST results.
  const accountGeneration = useRef(0)

  const minimumUnlockDateTime = getLocalDateTime()

  useEffect(() => {
    if (activeView !== 'received') {
      return
    }

    let isActive = true

    async function loadCapsules() {
      setReceivedCapsules([])
      setIsLoadingCapsules(true)
      setCapsuleLoadError('')

      try {
        const capsules = await getReceivedCapsules(activeDemoUser)

        if (isActive) {
          setReceivedCapsules(capsules)
        }
      } catch (error) {
        if (isActive) {
          setCapsuleLoadError(
            error instanceof Error
              ? error.message
              : 'Unable to load capsules. Please try again.',
          )
        }
      } finally {
        if (isActive) {
          setIsLoadingCapsules(false)
        }
      }
    }

    void loadCapsules()

    return () => {
      isActive = false
    }
  }, [activeView, refreshKey, activeDemoUser])

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()

    const newErrors: FormErrors = {
      title: '',
      message: '',
      recipient: '',
      unlockDateTime: '',
    }

    if (!title.trim()) {
      newErrors.title = 'Please enter a title.'
    }

    if (!message.trim()) {
      newErrors.message = 'Please enter a message.'
    }

    if (!recipient) {
      newErrors.recipient = 'Please select a recipient.'
    }

    if (!unlockDateTime) {
      newErrors.unlockDateTime = 'Please select an unlock date and time.'
    } else if (new Date(unlockDateTime).getTime() <= Date.now()) {
      newErrors.unlockDateTime = 'Unlock date and time must be in the future.'
    }

    setErrors(newErrors)
    setSuccessMessage('')
    setApiError('')

    const hasErrors = Object.values(newErrors).some(
      (error) => error !== '',
    )

    if (hasErrors) {
      return
    }

    const request: CapsuleCreateRequest = {
      title: title.trim(),
      message: message.trim(),
      recipient,
      unlockDateTime: new Date(unlockDateTime).toISOString(),
    }

    const submissionGeneration = accountGeneration.current
    setIsSubmitting(true)

    try {
      const response = await createCapsule(request, activeDemoUser)

      if (submissionGeneration !== accountGeneration.current) return

      setSuccessMessage(
        `Capsule created successfully! ID: ${response.id} | Status: ${response.status}`,
      )
    } catch (error) {
      if (submissionGeneration !== accountGeneration.current) return
      if (error instanceof Error) {
        setApiError(error.message)
      } else {
        setApiError('Something went wrong. Please try again.')
      }
    } finally {
      if (submissionGeneration === accountGeneration.current) {
        setIsSubmitting(false)
      }
    }
  }

  return (
    <main className="min-h-screen bg-slate-50 px-4 py-12 text-slate-900">
      <div className="mx-auto max-w-2xl">
        <header className="mb-8 text-center">
          <h1 className="text-4xl font-bold tracking-tight">EchoVault</h1>
          <p className="mt-3 text-slate-600">
            Send a message into the future.
          </p>
        </header>

        <div className="mb-6 rounded-xl bg-white p-4 shadow">
          <div className="mb-3 flex items-center justify-between">
            <label htmlFor="demoUser" className="font-medium">
              Switch demo account
            </label>
            <span className="rounded-full bg-blue-100 px-3 py-1 text-sm font-semibold text-blue-800">
              Active: {activeDemoUser === 'user1' ? 'Demo User 1' : 'Demo User 2'}
            </span>
          </div>

          <select
            id="demoUser"
            value={activeDemoUser}
            onChange={(event) => {
              accountGeneration.current += 1
              setActiveDemoUser(event.target.value as DemoUser)
              setReceivedCapsules([])
              setCapsuleLoadError('')
              setIsLoadingCapsules(activeView === 'received')
              setSuccessMessage('')
              setApiError('')
              setIsSubmitting(false)
              setTitle('')
              setMessage('')
              setRecipient('')
              setUnlockDateTime('')
              setErrors({
                title: '', message: '', recipient: '', unlockDateTime: '',
              })
            }}
            className="w-full rounded-lg border border-slate-300 bg-white px-4 py-3"
          >
            <option value="user1">Demo User 1</option>
            <option value="user2">Demo User 2</option>
          </select>
        </div>

        <nav className="mb-8 flex justify-center gap-4">
          <button
            type="button"
            onClick={() => setActiveView('create')}
            className={`rounded-lg px-5 py-2 font-medium ${
              activeView === 'create'
                ? 'bg-blue-700 text-white'
                : 'bg-white text-slate-700 shadow'
            }`}
          >
            Create Capsule
          </button>

          <button
            type="button"
            onClick={() => setActiveView('received')}
            className={`rounded-lg px-5 py-2 font-medium ${
              activeView === 'received'
                ? 'bg-blue-700 text-white'
                : 'bg-white text-slate-700 shadow'
            }`}
          >
            Received Capsules
          </button>
        </nav>

        {activeView === 'create' ? (
        <form
          onSubmit={handleSubmit}
          noValidate
          className="space-y-6 rounded-xl bg-white p-8 shadow-md"
        >
          <h2 className="text-2xl font-semibold">Create a time capsule</h2>

          <div>
            <label htmlFor="title" className="mb-2 block font-medium">
              Title
            </label>
            <input
              id="title"
              type="text"
              value={title}
              onChange={(event) => {
                setTitle(event.target.value)
                setErrors((previous) => ({ ...previous, title: '' }))
              }}
              placeholder="Give your capsule a title"
              aria-invalid={Boolean(errors.title)}
              aria-describedby={errors.title ? 'title-error' : undefined}
              className="w-full rounded-lg border border-slate-300 px-4 py-3 outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-200"
            />
            {errors.title && (
              <p id="title-error" className="mt-2 text-sm text-red-600">
                {errors.title}
              </p>
            )}
          </div>

          <div>
            <label htmlFor="message" className="mb-2 block font-medium">
              Message
            </label>
            <textarea
              id="message"
              value={message}
              onChange={(event) => {
                setMessage(event.target.value)
                setErrors((previous) => ({ ...previous, message: '' }))
              }}
              placeholder="Write your message here..."
              rows={6}
              aria-invalid={Boolean(errors.message)}
              aria-describedby={errors.message ? 'message-error' : undefined}
              className="w-full resize-y rounded-lg border border-slate-300 px-4 py-3 outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-200"
            />
            {errors.message && (
              <p id="message-error" className="mt-2 text-sm text-red-600">
                {errors.message}
              </p>
            )}
          </div>

          <div>
            <label htmlFor="recipient" className="mb-2 block font-medium">
              Recipient
            </label>
            <select
              id="recipient"
              value={recipient}
              onChange={(event) => {
                setRecipient(event.target.value)
                setErrors((previous) => ({ ...previous, recipient: '' }))
              }}
              aria-invalid={Boolean(errors.recipient)}
              aria-describedby={errors.recipient ? 'recipient-error' : undefined}
              className="w-full rounded-lg border border-slate-300 bg-white px-4 py-3 outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-200"
            >
              <option value="">Select a recipient</option>
              <option value="user1">Demo User 1</option>
              <option value="user2">Demo User 2</option>
            </select>
            {errors.recipient && (
              <p id="recipient-error" className="mt-2 text-sm text-red-600">
                {errors.recipient}
              </p>
            )}
          </div>

          <div>
            <label
              htmlFor="unlockDateTime"
              className="mb-2 block font-medium"
            >
              Unlock date and time
            </label>
            <input
              id="unlockDateTime"
              type="datetime-local"
              value={unlockDateTime}
              onChange={(event) => {
                setUnlockDateTime(event.target.value)
                setErrors((previous) => ({
                  ...previous,
                  unlockDateTime: '',
                }))
              }}
              min={minimumUnlockDateTime}
              aria-invalid={Boolean(errors.unlockDateTime)}
              aria-describedby={
                errors.unlockDateTime ? 'unlockDateTime-error' : undefined
              }
              className="w-full rounded-lg border border-slate-300 px-4 py-3 outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-200"
            />
            {errors.unlockDateTime && (
              <p
                id="unlockDateTime-error"
                className="mt-2 text-sm text-red-600"
              >
                {errors.unlockDateTime}
              </p>
            )}
            <p className="mt-2 text-sm text-slate-500">
              Your recipient will be able to open this capsule after the
              selected date and time.
            </p>
          </div>

          {successMessage && (
            <p
              role="status"
              className="break-words rounded-lg bg-green-50 p-3 text-sm text-green-700"
            >
              {successMessage}
            </p>
          )}

          {apiError && (
            <p
              role="alert"
              className="rounded-lg bg-red-50 p-3 text-sm text-red-700"
            >
              {apiError}
            </p>
          )}

          <button
            type="submit"
            disabled={isSubmitting}
            className="w-full rounded-lg bg-blue-700 px-4 py-3 font-semibold text-white transition hover:bg-blue-800 focus:outline-none focus:ring-2 focus:ring-blue-500 focus:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-60"
          >
            {isSubmitting ? 'Creating capsule...' : 'Create capsule'}
          </button>
        </form>
        ) : (
          <ReceivedCapsules
            capsules={receivedCapsules}
            isLoading={isLoadingCapsules}
            error={capsuleLoadError}
            onRetry={() => setRefreshKey((previous) => previous + 1)}
          />
        )}
      </div>
    </main>
  )
}

export default App
