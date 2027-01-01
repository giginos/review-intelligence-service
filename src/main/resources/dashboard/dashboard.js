const statusMessage = document.querySelector('#status');
const resultId = new URLSearchParams(location.search).get('id');

if (resultId !== null) {
    if (/^[1-9]\d{0,18}$/.test(resultId)) {
        document.querySelector('#result-id').value = resultId;
        loadResult(resultId);
    } else {
        statusMessage.textContent = 'Enter a positive result ID.';
    }
}

async function loadResult(id) {
    statusMessage.textContent = 'Opening stored result…';
    try {
        const response = await fetch(`/api/results/${encodeURIComponent(id)}`, {redirect: 'error', cache: 'no-store'});
        if (response.status === 404) {
            statusMessage.textContent = 'Stored result unavailable. It may have been revoked.';
            return;
        }
        if (response.status === 400) {
            statusMessage.textContent = 'Enter a valid result ID.';
            return;
        }
        if (!response.ok) {
            throw new Error('Result unavailable');
        }
        renderResult(await response.json());
    } catch {
        statusMessage.textContent = 'Could not load the stored result.';
    }
}

function renderResult(result) {
    const coverage = result.coverage;
    const run = result.run;
    const scope = run.scope;
    const versions = run.versions;
    statusMessage.textContent = `Result ${result.id} · ${result.status}${result.reason ? ` · ${result.reason}` : ''}`;
    showMetrics({
        'Eligible reviews': coverage.eligible,
        'Reviews analyzed': coverage.analyzed,
        'Reviews with matches': coverage.matched,
        'Precheck shortfall': coverage.shortfall
    });
    showFields(document.querySelector('#coverage'), {
        'Minimum required': coverage.minimum,
        'Quality limitations': result.limitations,
        'Uncertainty': result.uncertainty
    });
    showFields(document.querySelector('#run'), {
        'Snapshot ID': run.snapshotId,
        'Precheck run ID': run.precheckRunId,
        'As of': run.asOfDate,
        'Source': scope.sourceId,
        'Company': scope.companyId,
        'Review type': scope.reviewType,
        'Language': scope.language,
        'Adapter': versions.adapter,
        'Schema version': versions.schemaVersion,
        'Processing version': versions.processingVersion,
        'Grouping version': versions.groupingVersion,
        'Mode': run.usage ? 'Connector verification' : 'Standalone fixture analysis',
        'Usage and charges': describeUsage(run.usage)
    });
    const evidence = document.querySelector('#evidence');
    if (result.groups.length === 0) {
        appendText(evidence, 'p', 'No evidence groups in this result.');
    }
    for (const group of result.groups) {
        showGroup(evidence, group, coverage.eligible);
    }
    document.querySelector('#result').hidden = false;
}

function describeUsage(usage) {
    if (!usage) {
        return '0 model invocations · 0 external calls · 0 external charges';
    }
    return `${usage.requests} loopback attempts · ${usage.inputTokens ?? 'Unknown'} input tokens · `
        + `${usage.outputTokens ?? 'Unknown'} output tokens · 0 external charges`;
}

function showGroup(parent, group, eligible) {
    const details = appendText(parent, 'details');
    appendText(details, 'summary', `${group.theme} · ${group.evidence.length} of ${eligible} eligible reviews`);
    if (group.hypothesis) {
        showFields(appendText(details, 'dl'), {
            'Hypothesis': group.hypothesis.text,
            'KPI': group.hypothesis.kpi,
            'Validation action': group.hypothesis.validationAction
        });
    }
    for (const item of group.evidence) {
        appendText(details, 'h3', `Review ${item.reviewId}`);
        appendText(details, 'p', item.requestExcerpt ? 'Supports the hypothesis' : 'Theme evidence');
        appendText(details, 'blockquote', item.excerpt);
        if (item.requestExcerpt && item.requestExcerpt !== item.excerpt) {
            appendText(details, 'p', 'Supporting request');
            appendText(details, 'blockquote', item.requestExcerpt);
        }
    }
}

function showFields(list, fields) {
    for (const [label, value] of Object.entries(fields)) {
        appendText(list, 'dt', label);
        appendText(list, 'dd', value);
    }
}

function showMetrics(metrics) {
    const list = document.querySelector('#metrics');
    for (const [label, value] of Object.entries(metrics)) {
        const card = appendText(list, 'div');
        appendText(card, 'dt', label);
        appendText(card, 'dd', value);
    }
}

function appendText(parent, tag, value = '') {
    const element = document.createElement(tag);
    element.textContent = value;
    parent.append(element);
    return element;
}
