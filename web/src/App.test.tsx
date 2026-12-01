import { cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from './App'

const ORDER_ID = '11111111-2222-4333-8444-555555555555'
const keyboard = { id: 1, sku: 'KB', name: 'Keyboard', description: '', priceCents: 8900, available: 3 }

type Reply = { status: number; body: unknown } | 'network error'

let quantity: number
let checkouts: { key: string; body: { cartId: string; paymentMethod: string } }[]
let checkoutReplies: Reply[]
let orderReplies: string[]

const order = (status: string) => ({
  id: ORDER_ID,
  status,
  totalCents: 8900,
  items: [{ productId: 1, name: 'Keyboard', unitPriceCents: 8900, quantity: 1 }],
  events: [{ status, at: '2026-01-01T00:00:00Z' }],
})

const respond = (status: number, body: unknown) => new Response(JSON.stringify(body), { status })

async function fakeFetch(input: string | URL | Request, init?: RequestInit): Promise<Response> {
  const path = String(input)
  if (path.startsWith('/api/products')) return respond(200, { items: [keyboard, { ...keyboard, id: 2, name: 'Sold thing', available: 0 }] })
  if (path.startsWith('/api/carts/')) {
    if (init?.method === 'PUT') quantity = JSON.parse(String(init.body)).quantity
    if (init?.method === 'DELETE') quantity = 0
    const items = quantity
      ? [{ productId: 1, name: 'Keyboard', unitPriceCents: 8900, quantity, lineTotalCents: 8900 * quantity, available: 3 }]
      : []
    return respond(200, { cartId: 'c', items, totalCents: 8900 * quantity, unavailableProductIds: [] })
  }
  if (path === '/api/checkout') {
    const key = new Headers(init?.headers).get('Idempotency-Key')!
    checkouts.push({ key, body: JSON.parse(String(init?.body)) })
    const reply = checkoutReplies.shift()!
    if (reply === 'network error') throw new TypeError('network down')
    return respond(reply.status, reply.body)
  }
  if (path === `/api/orders/${ORDER_ID}`) return respond(200, order(orderReplies.length > 1 ? orderReplies.shift()! : orderReplies[0]!))
  throw new Error(`Unexpected call ${path}`)
}

beforeEach(() => {
  quantity = 0
  checkouts = []
  checkoutReplies = []
  orderReplies = ['PAID']
  localStorage.clear()
  location.hash = ''
  vi.stubGlobal('fetch', vi.fn(fakeFetch))
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

const click = async (name: string | RegExp) => userEvent.click(await screen.findByRole('button', { name }))

async function addKeyboard() {
  render(<App />)
  await waitFor(() => expect(screen.getByRole('button', { name: 'Add Keyboard to cart' }).hasAttribute('disabled')).toBe(false))
  await click('Add Keyboard to cart')
  await screen.findByRole('button', { name: 'Check out' })
}

test('buys a product and shows the paid order', async () => {
  checkoutReplies = [{ status: 201, body: order('PAID') }]
  await addKeyboard()
  await click('Check out')
  await screen.findByRole('heading', { name: 'Paid' })
  expect(checkouts[0]!.body.paymentMethod).toBe('SIMULATED_APPROVE')
})

test('changes and removes quantities', async () => {
  await addKeyboard()
  await click('One more Keyboard')
  await screen.findAllByText('$178.00')
  await click('One less Keyboard')
  await waitFor(() => expect(quantity).toBe(1))
  await click('One less Keyboard')
  await screen.findByText('Your cart is empty.')
})

test('sold-out products cannot be added', async () => {
  await addKeyboard()
  expect(screen.getByRole('button', { name: 'Add Sold thing to cart' }).hasAttribute('disabled')).toBe(true)
})

test.each<[string, Reply]>([
  ['the network fails', 'network error'],
  ['there are too many requests', { status: 429, body: null }],
  ['the server answers 503', { status: 503, body: { detail: 'Temporarily unavailable' } }],
])('retries with the same key and method when %s, even after a reload', async (_, failure) => {
  checkoutReplies = [failure, { status: 201, body: order('PAID') }]
  await addKeyboard()
  await userEvent.selectOptions(screen.getByRole('combobox'), 'SIMULATED_TIMEOUT')
  await click('Check out')
  await screen.findByRole('button', { name: 'Retry checkout' })
  expect(screen.getByRole('combobox').hasAttribute('disabled')).toBe(true)
  expect(screen.getByRole('button', { name: 'One more Keyboard' }).hasAttribute('disabled')).toBe(true)

  cleanup()
  render(<App />)
  await click('Retry checkout')
  await screen.findByRole('heading', { name: 'Paid' })
  expect(checkouts[1]).toEqual(checkouts[0])
})

test('a definite refusal shows the reason and the next try gets a new key', async () => {
  checkoutReplies = [
    { status: 409, body: { detail: 'Not enough stock for Keyboard' } },
    { status: 201, body: order('PAID') },
  ]
  await addKeyboard()
  await click('Check out')
  expect((await screen.findByRole('alert')).textContent).toBe('Not enough stock for Keyboard')
  await click('Check out')
  await screen.findByRole('heading', { name: 'Paid' })
  expect(checkouts[1]!.key).not.toBe(checkouts[0]!.key)
})

test('a declined payment shows the failed order', async () => {
  checkoutReplies = [{ status: 402, body: order('PAYMENT_FAILED') }]
  orderReplies = ['PAYMENT_FAILED']
  await addKeyboard()
  await click('Check out')
  await screen.findByRole('heading', { name: 'Payment failed' })
})

test('a pending order updates by itself', async () => {
  orderReplies = ['PENDING_PAYMENT', 'PAID']
  location.hash = `#/orders/${ORDER_ID}`
  render(<App />)
  await screen.findByRole('heading', { name: 'Waiting for payment' })
  await screen.findByRole('heading', { name: 'Paid' }, { timeout: 5000 })
})
