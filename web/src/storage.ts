import type { Attempt } from './api'

const CART = 'commerceflow.cartId'
const ATTEMPT = 'commerceflow.attempt'

export function cartId(): string {
  let id = localStorage.getItem(CART)
  if (!id) {
    id = crypto.randomUUID()
    localStorage.setItem(CART, id)
  }
  return id
}

/** Kept in storage so that reloading the page in the middle of a checkout still retries the same purchase. */
export function loadAttempt(): Attempt | null {
  const saved = localStorage.getItem(ATTEMPT)
  return saved ? (JSON.parse(saved) as Attempt) : null
}

export function saveAttempt(attempt: Attempt | null) {
  if (attempt) localStorage.setItem(ATTEMPT, JSON.stringify(attempt))
  else localStorage.removeItem(ATTEMPT)
}
