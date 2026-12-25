# **Clustering benchmark report — updated with ONNX Runtime 1.27.0**

## **1. Executive summary**

The new ONNX Runtime 1.27.0 results match the unrestricted results from 1.29.0 and 1.32.0 exactly, across both images and videos.

**ONNX Runtime 1.27.0 is now the best measured configuration for this benchmark.**

- Video macro recall: **91.07%**
- Image macro recall: **96.91%**
- Package size: **110.56 MB**
- It delivers identical measured results to 1.29.0 and 1.32.0 with a smaller package.
- Restricting cluster statistics to the top 10 or top 20 reduces video recall to 87.50%.
- Recall remains the priority because missed associations create fragmentation, while users can manually correct incorrectly grouped items.

## **2. Benchmark configuration**

The unrestricted benchmarks use:

| Setting              | Configuration                     |
| -------------------- | --------------------------------- |
| Video frame selector | Uniform Temporal Stratified DHash |
| Frame count          | 10                                |
| Clustering algorithm | Temporal Adjusted Incremental     |
| Merge strategy       | Transitive pairwise merging       |
| Cluster statistics   | Unrestricted                      |
| ONNX Runtime         | 1.27.0, 1.29.0, 1.32.0            |

Frame-selector approaches have also been tested separately. Their results are outside the scope of this clustering/runtime comparison.

The supplied clustering results do not compare different clustering algorithms. They evaluate Temporal Adjusted Incremental clustering with different runtime versions and cluster-statistics limits.

## **3. ONNX Runtime comparison**

### **Unrestricted cluster statistics**

| ONNX Runtime  | Video precision | Video recall | Image precision | Image recall |
| ------------- | --------------- | ------------ | --------------- | ------------ |
| 1.27.0        | 87.64%          | **91.07%**   | 96.68%          | **96.91%**   |
| 1.29.0        | 87.64%          | **91.07%**   | 96.68%          | **96.91%**   |
| 1.32.0        | 87.64%          | **91.07%**   | 96.68%          | **96.91%**   |
| 1.22.0–1.25.1 | 70.83%          | 84.23%       | 97.11%          | 93.14%       |

The three newer runtime versions produce identical macro metrics and individual label results.

Compared with the grouped 1.22.0–1.25.1 benchmark:

| Media | Older grouped range | 1.27.0 / 1.29.0 / 1.32.0 | Recall improvement |
| ----- | ------------------- | ------------------------ | ------------------ |
| Video | 84.23%              | 91.07%                   | **+6.85 pp**       |
| Image | 93.14%              | 96.91%                   | **+3.76 pp**       |

This indicates a substantial difference associated with runtime version. It is consistent with runtime-dependent differences in inference or embedding output, although the benchmarks do not establish the underlying cause. The grouped older result also does not identify which individual version introduced the difference.

### **Cluster statistics limit**

The 1.32.0 results allow a direct comparison of unrestricted, top-10 and top-20 configurations.

| Cluster statistics           | Video recall | Image recall |
| ---------------------------- | ------------ | ------------ |
| Unrestricted                 | **91.07%**   | 96.91%       |
| Top 10                       | 87.50%       | 96.91%       |
| Top 20                       | 87.50%       | 96.91%       |
| Difference from unrestricted | **−3.57 pp** | 0 pp         |

Top 10 and top 20 produce identical macro results.

The largest individual change is in Podcast video recall:

| Configuration | True positives | False negatives | Recall |
| ------------- | -------------- | --------------- | ------ |
| Unrestricted  | 13             | 8               | 61.90% |
| Top 10        | 7              | 14              | 33.33% |
| Top 20        | 7              | 14              | 33.33% |

The restricted configurations miss six additional Podcast items. This contributes to their lower video recall.

## **4. Label-level findings**

The following results apply to unrestricted clustering on ONNX Runtime 1.27.0, 1.29.0 and 1.32.0. Their individual label metrics are identical.

### **Video**

| Label      | TP | FP | FN | Recall |
| ---------- | -- | -- | -- | ------ |
| Riverview  | 2  | 0  | 1  | 66.67% |
| Podcast    | 13 | 0  | 8  | 61.90% |
| Spider     | 1  | 0  | 0  | 100%   |
| Movies/TV  | 7  | 2  | 0  | 100%   |
| Party      | 5  | 1  | 0  | 100%   |
| Art        | 1  | 0  | 0  | 100%   |
| Properties | 3  | 0  | 0  | 100%   |
| Carpark    | 2  | 3  | 0  | 100%   |

- Podcast is the weakest video category, with eight missed items.
- Riverview has one missed item.
- All recorded video false negatives occur in these two categories.
- Carpark has three false positives despite full recall.
- Bookpage, Bag and Clothes have no measurable video results; they are not zero-recall failures.

### **Images**

| Label     | TP  | FP | FN | Recall |
| --------- | --- | -- | -- | ------ |
| Bookpage  | 259 | 0  | 5  | 98.11% |
| Riverview | 30  | 1  | 0  | 100%   |
| Bag       | 8   | 0  | 0  | 100%   |
| Spider    | 5   | 0  | 1  | 83.33% |
| Clothes   | 5   | 1  | 0  | 100%   |
| Art       | 3   | 0  | 0  | 100%   |

- Spider has the weakest image recall at 83.33%.
- Bookpage has five missed items but maintains 98.11% recall.
- Podcast, Movies/TV, Party, Properties and Carpark have no measurable image results.

Macro recall averages labels with measurable results. Labels without evaluated items are not counted as recall failures.

## **5. Precision versus recall**

Recall is the more relevant optimisation metric for gallery organisation.

- **Low recall:** Related items are missed, leaving fragmented clusters.
- **Low precision:** Unrelated items are included in clusters.
- Users can manually merge clusters and move incorrectly grouped items.
- Fragmentation is therefore more costly than a manageable number of false positives.

The results support prioritising recall rather than maximising precision.

## **6. ONNX Runtime package sizes**

| Version | arm64-v8a | armeabi-v7a | x86   | x86_64 | Total         |
| ------- | --------- | ----------- | ----- | ------ | ------------- |
| 1.22.0  | 17.37     | 12.63       | 20.52 | 20.87  | **71.39 MB**  |
| 1.24.1  | 24.57     | 17.46       | 29.52 | 29.79  | **101.34 MB** |
| 1.25.1  | 25.82     | 18.36       | 31.16 | 31.34  | **106.68 MB** |
| 1.27.0  | 26.69     | 19.08       | 32.39 | 32.40  | **110.56 MB** |
| 1.29.0  | 30.63     | 21.67       | 36.66 | 36.69  | **125.65 MB** |
| 1.30.0  | 31.46     | 22.23       | 37.45 | 37.53  | **128.67 MB** |
| 1.31.0  | 32.62     | 23.06       | 38.85 | 38.94  | **133.47 MB** |
| 1.32.0  | 34.63     | 24.60       | 41.32 | 42.89  | **143.44 MB** |

Package-size comparison:

- 1.27.0 is **15.09 MB smaller** than 1.29.0.
- 1.27.0 is **32.88 MB smaller** than 1.32.0.
- 1.27.0 is approximately 55% larger than 1.22.0, but achieves substantially higher measured recall.

## **7. Optimal measured configuration**

| Setting            | Selected configuration            |
| ------------------ | --------------------------------- |
| Frame selector     | Uniform Temporal Stratified DHash |
| Frame count        | 10                                |
| Clustering         | Temporal Adjusted Incremental     |
| Merge strategy     | Transitive pairwise merging       |
| Cluster statistics | Unrestricted                      |
| ONNX Runtime       | **1.27.0**                        |

**Why 1.27.0:**

1. It achieves 91.07% video recall and 96.91% image recall.
2. It matches the measured results of 1.29.0 and 1.32.0 exactly.
3. It is 15.09 MB smaller than 1.29.0 and 32.88 MB smaller than 1.32.0.
4. Unrestricted cluster statistics avoid the measured video recall loss associated with top-10 and top-20 limits.
5. It offers the same measured clustering performance as the later tested versions with a smaller package.

**Conclusion:** ONNX Runtime 1.27.0 with Temporal Adjusted Incremental clustering, transitive pairwise merging and unrestricted cluster statistics is the strongest measured configuration. It matches the best observed recall while keeping the package smaller than the later tested runtime versions.