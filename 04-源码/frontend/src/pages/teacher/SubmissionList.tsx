import { Alert, Button, Space, Table, Tag, Typography } from 'antd';
import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { useNavigate, useParams } from 'react-router-dom';
import dayjs from 'dayjs';
import { AnalysisRetryButton } from '@/components/AnalysisRetryButton';
import { teacherApi } from '@/api/teacher.api';
import { TablePageSkeleton } from '@/components/skeletons/PageSkeletons';
import { SEVERITY_LABEL, STATE_LABEL } from '@/constants/copy';
import type { TeacherReviewInboxItem } from '@/types/domain';
import { Severity, SubmissionState } from '@/types/enums';

const { Title, Text } = Typography;

function canOpenSubmission(record: TeacherReviewInboxItem) {
  return record.analyzeStatus === 'DONE';
}

function analyzeStatusText(status?: TeacherReviewInboxItem['analyzeStatus']) {
  if (status === 'FAILED') {
    return '分析失败';
  }
  if (status === 'DONE') {
    return '已完成';
  }
  if (status === 'RUNNING') {
    return '分析中';
  }
  return '待分析';
}

function renderRisk(record: TeacherReviewInboxItem) {
  const severity = record.riskSeverity;
  const score = record.riskScore;
  if (record.analyzeStatus !== 'DONE' || severity == null || score == null) {
    return <Tag bordered={false}>{analyzeStatusText(record.analyzeStatus)}</Tag>;
  }
  return (
    <Tag
      color={severity === Severity.HIGH ? 'red' : severity === Severity.MID ? 'gold' : 'green'}
      bordered={false}
    >
      {score} / {SEVERITY_LABEL[severity]}
    </Tag>
  );
}

export default function SubmissionList() {
  const { taskId = '' } = useParams();
  const nav = useNavigate();
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  const query = useQuery({
    refetchInterval: 5000,
    queryKey: ['task-submissions', taskId, page, pageSize],
    queryFn: () => teacherApi.listSubmissions(taskId, { page, size: pageSize }),
    enabled: !!taskId,
  });
  const data = query.data;
  const rows: TeacherReviewInboxItem[] = data?.records || [];

  if (query.error) return <Alert type="error" showIcon message="提交列表加载失败" description={query.error.message} action={<Button onClick={() => void query.refetch()}>重试</Button>} />;

  if (query.isLoading || !data) {
    return <TablePageSkeleton />;
  }

  return (
    <div>
      <Title level={3}>任务提交列表</Title>
      <Text type="secondary" style={{ display: 'block', marginBottom: 16 }}>
        当前共 {data.total} 份提交。分析尚未完成的记录会保留在列表里，但不会开放正文详情。
      </Text>
      <Table
        dataSource={rows}
        rowKey="submissionId"
        pagination={{ current: page, pageSize, total: data.total, showSizeChanger: true, onChange: (nextPage, nextSize) => { setPage(nextPage); setPageSize(nextSize); } }}
        onRow={(record) => ({
          ...(canOpenSubmission(record) ? { onClick: () => nav(`/t/submission/${record.submissionId}`) } : {}),
          style: { cursor: canOpenSubmission(record) ? 'pointer' : 'not-allowed' },
        })}
        locale={{ emptyText: '暂无提交数据' }}
        columns={[
          {
            title: '学生',
            render: (_, record: TeacherReviewInboxItem) => (
              <>
                <Text strong>{record.studentName}</Text>{' '}
                <Text type="secondary" style={{ fontSize: 12 }}>{record.studentId}</Text>
              </>
            ),
          },
          {
            title: '状态',
            dataIndex: 'state',
            render: (submissionState: SubmissionState) => <Tag bordered={false}>{STATE_LABEL[submissionState]}</Tag>,
          },
          { title: '字数', dataIndex: 'wordCount', width: 90 },
          {
            title: '提交时间',
            dataIndex: 'submittedAt',
            render: (value?: string | null) => value ? dayjs(value).format('MM-DD HH:mm') : '-',
          },
          {
            title: '风险',
            render: (_, record: TeacherReviewInboxItem) => renderRisk(record),
          },
          {
            title: '最高同作业相似度',
            dataIndex: 'maxPeerSimilarityScore',
            width: 130,
            render: (value: number) => value > 0 ? value : '-',
          },
          {
            title: '相似对象数',
            dataIndex: 'similarPeerCount',
            width: 110,
            render: (value: number) => value > 0 ? value : '-',
          },
          {
            title: '操作',
            render: (_, record: TeacherReviewInboxItem) => (
              <Space size={4}>
                {record.analyzeStatus === 'FAILED' ? <AnalysisRetryButton submissionId={record.submissionId} /> : <Button
                  type="link"
                  disabled={!canOpenSubmission(record)}
                  onClick={(event) => {
                    event.stopPropagation();
                    if (!canOpenSubmission(record)) {
                      return;
                    }
                    nav(`/t/submission/${record.submissionId}`);
                  }}
                >
                  {canOpenSubmission(record) ? '去复核' : analyzeStatusText(record.analyzeStatus)}
                </Button>}
                <Button
                  type="link"
                  onClick={(event) => {
                    event.stopPropagation();
                    nav(`/t/risks?taskId=${taskId}&submissionId=${record.submissionId}`);
                  }}
                >
                  查看相似
                </Button>
              </Space>
            ),
          },
        ]}
      />
    </div>
  );
}
