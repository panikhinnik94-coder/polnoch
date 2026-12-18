package dev.polnoch.core;

import java.util.Arrays;

/**
 * v0.6.3 (Issue #24): the open list of an enemy's way over the blocks without an object a node: a binary heap of
 * estimates, packed block positions and the costs they were put in with, in three arrays, taken out in the order {@link
 * java.util.PriorityQueue} would take nodes compared by their estimates (the same sifting as {@link CellHeap}): the same
 * ways as before, ties included.
 */
public final class NodeHeap {
	private double[] keys;
	private long[] values;
	private double[] costs;
	private int size;

	public NodeHeap(int capacity) {
		this.keys = new double[Math.max(4, capacity)];
		this.values = new long[Math.max(4, capacity)];
		this.costs = new double[Math.max(4, capacity)];
	}

	public boolean isEmpty() {
		return this.size == 0;
	}

	public void clear() {
		this.size = 0;
	}

	/** A node: its estimate (the order), its position, its cost when it was put in. */
	public void push(double key, long value, double cost) {
		if (this.size == this.keys.length) {
			this.keys = Arrays.copyOf(this.keys, this.size * 2);
			this.values = Arrays.copyOf(this.values, this.size * 2);
			this.costs = Arrays.copyOf(this.costs, this.size * 2);
		}

		int k = this.size++;

		while (k > 0) {
			int parent = (k - 1) >>> 1;

			if (Double.compare(key, this.keys[parent]) >= 0) {
				break;
			}

			this.keys[k] = this.keys[parent];
			this.values[k] = this.values[parent];
			this.costs[k] = this.costs[parent];
			k = parent;
		}

		this.keys[k] = key;
		this.values[k] = value;
		this.costs[k] = cost;
	}

	/** The cost at the top (the least). */
	public double topKey() {
		return this.keys[0];
	}

	/** The position at the top. */
	public long topValue() {
		return this.values[0];
	}

	/** The cost the node at the top was put in with. */
	public double topCost() {
		return this.costs[0];
	}

	/** Takes the top away. */
	public void pop() {
		int n = --this.size;

		if (n <= 0) {
			this.size = Math.max(0, n);
			return;
		}

		double key = this.keys[n];
		long value = this.values[n];
		double cost = this.costs[n];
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
			this.costs[k] = this.costs[child];
			k = child;
		}

		this.keys[k] = key;
		this.values[k] = value;
		this.costs[k] = cost;
	}
}
