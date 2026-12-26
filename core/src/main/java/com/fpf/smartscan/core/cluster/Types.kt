package com.fpf.smartscan.core.cluster

import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscansdk.core.cluster.ClusterResult

typealias MediaTypedItemId = Pair<Long, MediaType>
typealias MediaClusterResult = ClusterResult<MediaTypedItemId>
