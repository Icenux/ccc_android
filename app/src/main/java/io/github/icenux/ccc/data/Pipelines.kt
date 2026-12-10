package io.github.icenux.ccc.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ccc's workflows (Icenux/ccc_TUI#435, src/ccc/api_pipelines.py): its automations of AI, shell, HTTP and approval
// steps. The app follows them, starts one, answers the step a run waits at and stops a run; it never changes one.
// ("Pipelines" as ccc's API calls them: a conversation's workflows are its chain of agents, data/MoreModels.kt.)

/** One input of a workflow: what a run is started with when nothing else is given. */
@Serializable
data class PipelineInput(val name: String, val default: String = "", val description: String = "")

/** A workflow as GET /pipelines lists it. [canRun]: ccc lets the app start it (`ccc api skip-permissions on`). */
@Serializable
data class Pipeline(
    val name: String,
    val title: String = "",
    val description: String = "",
    /** The nodes in their order, one line: "issues (HTTP) → sum (AI) → tell (notify)". */
    val steps: String = "",
    val triggers: List<String> = emptyList(),
    val enabled: Boolean = true,
    @SerialName("next_run_at") val nextRunAt: String? = null,
    val inputs: List<PipelineInput> = emptyList(),
    @SerialName("last_run") val lastRun: PipelineRun? = null,
    @SerialName("can_run") val canRun: Boolean = false,
)

/** One node of a run: how its last attempt went; [input], [output] and [error] masked and cut by ccc. */
@Serializable
data class PipelineNode(
    val id: String,
    val type: String = "",
    @SerialName("type_label") val typeLabel: String = "",
    val title: String = "",
    /** "pending", "running", "done", "skipped", "error", "reused", "waiting", "approved", "rejected". */
    val status: String = "pending",
    @SerialName("status_label") val statusLabel: String = "",
    val input: String = "",
    val output: String = "",
    val error: String = "",
    val attempt: Int = 0,
)

/** A run of a workflow; [nodes] and [input] only in GET /pipeline-runs/{id} (and the answers that show one run). */
@Serializable
data class PipelineRun(
    val id: Int,
    val pipeline: String = "",
    val title: String = "",
    /** "queued", "running", "succeeded", "failed", "stopping", "stopped". */
    val status: String = "",
    @SerialName("status_label") val statusLabel: String = "",
    val finished: Boolean = false,
    val trigger: String = "",
    val error: String = "",
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("finished_at") val finishedAt: String? = null,
    /** The approval step it waits at for you; null when none. */
    @SerialName("waiting_node") val waitingNode: String? = null,
    val input: Map<String, String> = emptyMap(),
    val nodes: List<PipelineNode> = emptyList(),
)
