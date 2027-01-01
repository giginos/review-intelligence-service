const statusMessage = document.querySelector('#status');
const query = new URLSearchParams(location.search);
const resultId = query.get('id');
const comparison = query.get('mode') === 'comparison';
document.querySelector('#result-mode').value = comparison ? 'comparison' : 'standalone';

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
        const resource = comparison ? 'comparisons' : 'results';
        const response = await fetch(`/api/${resource}/${encodeURIComponent(id)}`, {redirect: 'error', cache: 'no-store'});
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
        const render = comparison ? renderComparison : renderResult;
        render(await response.json());
    } catch {
        statusMessage.textContent = 'Could not load the stored result.';
    }
}

function renderComparison(result) {
    const report = result.report;
    statusMessage.textContent = `Comparison ${result.id} · ${report.status}${report.reason ? ` · ${report.reason}` : ''}`;
    showMetrics({
        'Target eligible': report.target.eligible,
        'Comparator eligible': report.comparator.eligible,
        'Minimum per company': report.minimum
    });
    showFields(document.querySelector('#coverage'), {
        'Common publication period': report.period ? `${report.period.from} to ${report.period.through}` : 'Unavailable',
        'As of': report.asOfDate,
        'Relationship': report.relationship ?? 'Unavailable',
        'Quality limitations': report.limitations
    });
    const run = document.querySelector('#run');
    const panel = run.parentNode;
    showFields(run, {
        'Policy version': report.versions.policy,
        'Adapter': report.versions.extraction.adapter,
        'Schema version': report.versions.extraction.schema,
        'Processing version': report.versions.extraction.processing,
        'Grouping version': report.versions.grouping,
        'Usage and charges': '0 model invocations · 0 external charges'
    });
    showCohort(panel, run, 'Target', report.target);
    showCohort(panel, run, 'Comparator', report.comparator);
    const evidence = document.querySelector('#evidence');
    if (report.themes.length === 0) {
        appendText(evidence, 'p', 'No evidence groups in this comparison.');
    }
    for (const theme of report.themes) {
        showComparisonTheme(evidence, theme);
    }
    document.querySelector('#result').hidden = false;
}

function showCohort(panel, anchor, label, cohort) {
    const group = document.createElement('div');
    panel.insertBefore(group, anchor);
    appendText(group, 'h3', `${label} · ${cohort.scope.companyId}`);
    showFields(appendText(group, 'dl'), {
        'Snapshot ID': cohort.snapshotId,
        'Source': cohort.scope.sourceId ?? 'Mixed or unavailable',
        'Review type': cohort.scope.reviewType,
        'Language': cohort.scope.language,
        'Imported reviews': cohort.raw,
        'Retained reviews': cohort.retained,
        'Outside common period': cohort.outsidePeriod ?? 'Unavailable',
        'Shortfall': cohort.shortfall,
        'Import exclusions': describeCounts(cohort.exclusions),
        'Retained review ages': describeCounts(cohort.ages),
        'Retained sources': describeCounts(cohort.distribution?.sources),
        'Retained companies': describeCounts(cohort.distribution?.companies),
        'Retained review types': describeCounts(cohort.distribution?.reviewTypes),
        'Retained languages': describeCounts(cohort.distribution?.languages)
    });
}

function describeCounts(counts) {
    if (!counts) {
        return 'Unavailable';
    }
    return Object.entries(counts).sort(([left], [right]) => left.localeCompare(right))
        .map(([key, count]) => `${key}: ${count}`).join(' · ') || 'None';
}

function showComparisonTheme(parent, theme) {
    const details = appendText(parent, 'details');
    appendText(details, 'summary', `${theme.name} · Target ${theme.target.percent}% · Comparator ${theme.comparator.percent}%`
        + roundedRateNote(theme.target, theme.comparator));
    if (theme.hypothesis) {
        showFields(appendText(details, 'dl'), {
            'Unverified hypothesis': theme.hypothesis.hypothesis,
            'Supporting target reviews': theme.target.evidence.filter(item => item.supportingRequest)
                .map(item => item.reviewId).join(', '),
            'KPI': theme.hypothesis.kpi,
            'Validation action': theme.hypothesis.validationAction
        });
    }
    showComparisonSide(details, 'Target', theme.target);
    showComparisonSide(details, 'Comparator', theme.comparator);
}

function roundedRateNote(target, comparator) {
    if (target.percent !== comparator.percent) {
        return '';
    }
    const targetProduct = BigInt(target.matched) * BigInt(comparator.eligible);
    const comparatorProduct = BigInt(comparator.matched) * BigInt(target.eligible);
    if (targetProduct === comparatorProduct) {
        return '';
    }
    const higher = targetProduct > comparatorProduct ? 'Target' : 'Comparator';
    return ` · ${higher} has the higher exact rate`;
}

function showComparisonSide(parent, label, side) {
    appendText(parent, 'h3', `${label} · ${side.matched} of ${side.eligible} eligible reviews (${side.percent}%)`);
    for (const item of side.evidence) {
        appendText(parent, 'p', `Review ${item.reviewId}${item.supportingRequest ? ' · Qualifying request' : ''}`);
        appendText(parent, 'blockquote', item.excerpt);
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
