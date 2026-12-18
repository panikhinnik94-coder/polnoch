package dev.polnoch.map;

import java.util.Arrays;

/**
 * v0.6.3 (Issue #24): the open list of a search over the portals of a room graph (the way of a noise, the corridor of an
 * enemy's way) without an object a step: a binary heap of costs and portal numbers in two arrays. It takes them out in
 * the order {@link java.util.PriorityQueue} would with a comparator of the costs (the same sifting), so a search over it
 * finds the same ways as before, ties included.
 */
public final class PortalHeap {
	private double[] keys;
	private int[] values;
	private int size;

	public PortalHeap(int capacity) {
		this.keys = new double[Math.max(4, capacity)];
		this.values = new int[Math.max(4, capacity)];
	}

	public boolean isEmpty() {
		return this.size == 0;
	}

	public void clear() {
		this.size = 0;
	}

	public void push(double key, int value) {
		if (this.size == this.keys.length) {
			this.keys = Arrays.copyOf(this.keys, this.size * 2);
			this.values = Arrays.copyOf(this.values, this.size * 2);
		}

		int k = this.size++;

		while (k > 0) {
			int parent = (k - 1) >>> 1;

			if (Double.compare(key, this.keys[parent]) >= 0) {
				break;
			}

			this.keys[k] = this.keys[parent];
			this.values[k] = this.values[parent];
			k = parent;
		}

		this.keys[k] = key;
		this.values[k] = value;
	}

	/** The cost at the top (the least). */
	public double topKey() {
		return this.keys[0];
	}

	/** The portal at the top. */
	public int topValue() {
		return this.values[0];
	}

	/** Takes the top away. */
	public void pop() {
		int n = --this.size;

		if (n <= 0) {
			this.size = Math.max(0, n);
			return;
		}

		double key = this.keys[n];
		int value = this.values[n];
		int k = 0;
		int half = n >>> 1;

		while (k < half) {
			int child = (k << 1) + 1;
			int right = child + 1;

			if (right < n && Double.compare(this.keys[child], this.keys[right]) > 0) {
				child = right;
			}

			if (Double.compare(key, this.keys[child]) <= 0) {
				break;
			}

			this.keys[k] = this.keys[child];
			this.values[k] = this.values[child];
			k = child;
		}

		this.keys[k] = key;
		this.values[k] = value;
	}
}
