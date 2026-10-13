import { DataLoadError } from '@/components/DataLoadError';
import { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  Button,
  Card,
  Descriptions,
  Drawer,
  Empty,
  Space,
  Select,
  Table,
  Tag,
  Typography,
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useNavigate, useSearchParams } from 'react-router-dom';
import dayjs from 'dayjs';
import { teacherApi } from '@/api/teacher.api';
import { TablePageSkeleton } from '@/components/skeletons/PageSkeletons';
import { SEVERITY_LABEL, SIMILARITY_STATUS_LABEL } from '@/constants/copy';
import type { TeacherSimilarityCluster, TeacherSimilarityPairItem } from '@/types/domain';
import { Severity, SimilarityPairStatus } from '@/types/enums';

const { Title, Text, Paragraph } = Typography;

const PAGE_SIZE = 20;

export default function TeacherSimilarityBoardPage() {
  const nav = useNavigate();
  const qc = useQueryClient();
  const [searchParams, setSearchParams] = useSearchParams();

  const initialCourseId = searchParams.get('courseId') || undefined;
  const initialTaskId = searchParams.get('taskId') || undefined;
  const initialSubmissionId = searchParams.get('submissionId') || undefined;
  const initialSeverity = (searchParams.get('severity') as Severity | null) || undefined;
  const initialStatus = (searchParams.get('status') as SimilarityPairStatus | null) || undefined;

  const [courseId, setCourseId] = useState<string | undefined>(initialCourseId);
  const [taskId, setTaskId] = useState<string | undefined>(initialTaskId);
  const [submissionId, setSubmissionId] = useState<string | undefined>(initialSubmissionId);
  const [severity, setSeverity] = useState<Severity | undefined>(initialSeverity);
  const [status, setStatus] = useState<SimilarityPairStatus | undefined>(initialStatus);
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(PAGE_SIZE);
  const [activePairId, setActivePairId] = useState<string | null>(null);

  const coursesQuery = useQuery({
    queryKey: ['teacher-courses'],
    queryFn: () => teacherApi.listCourses(),
  });
  const taskPageQuery = useQuery({
    queryKey: ['teacher-tasks', 'filters'],
    queryFn: () => teacherApi.listTasks({ page: 1, size: 100 }),
  });
  const boardQuery = useQuery({
    queryKey: ['teacher-similarity-board', courseId || '', taskId || '', submissionId || '', severity || '', status || '', page, pageSize],
    queryFn: () => teacherApi.listSimilarityBoard({
      ...(courseId ? { courseId } : {}),
      ...(taskId ? { taskId } : {}),
      ...(submissionId ? { submissionId } : {}),
      ...(severity ? { severity } : {}),
      ...(status ? { status } : {}),
      page,
      size: pageSize,
    }),
  });
  const { data: clusters = [] } = useQuery({
    queryKey: ['teacher-similarity-clusters', taskId || ''],
    queryFn: () => teacherApi.listTaskSimilarityClusters(taskId!),
    enabled: !!taskId,
  });
  const { data: detail, isLoading: detailLoading } = useQuery({
    queryKey: ['teacher-similarity-pair', activePairId || ''],
    queryFn: () => teacherApi.getSimilarityPair(activePairId!),
    enabled: !!activePairId,
  });

  const courses = coursesQuery.data ?? [];
  const taskPage = taskPageQuery.data;
  const data = boardQuery.data;
  const tasks = taskPage?.records || [];
  const taskOptions = useMemo(
    () => tasks.filter((task) => !courseId || task.courseId === courseId),
    [courseId, tasks],
  );

  useEffect(() => {
    if (taskId && !taskOptions.some((task) => task.id === taskId)) {
      setTaskId(undefined);
      setPage(1);
    }
  }, [taskId, taskOptions]);

  useEffect(() => {
    const next = new URLSearchParams();
    if (courseId) next.set('courseId', courseId);
    if (taskId) next.set('taskId', taskId);
    if (submissionId) next.set('submissionId', submissionId);
    if (severity) next.set('severity', severity);
    if (status) next.set('status', status);
    setSearchParams(next, { replace: true });
  }, [courseId, taskId, severity, setSearchParams, status, submissionId]);

  const actionPair = useMutation({
    mutationFn: (args: { pairId: string; action: 'CONFIRM' | 'DISMISS' | 'RESET' }) =>
      teacherApi.actionSimilarityPair(args.pairId, { action: args.action }),
    onSuccess: (_, args) => {
      qc.invalidateQueries({ queryKey: ['teacher-similarity-board'] });
      qc.invalidateQueries({ queryKey: ['teacher-similarity-pair', args.pairId] });
      qc.invalidateQueries({ queryKey: ['teacher-similarity-clusters'] });
      qc.invalidateQueries({ queryKey: ['task-submissions'] });
      qc.invalidateQueries({ queryKey: ['teacher-submission-similarity'] });
    },
  });

  const rows = data?.records || [];

  const pageLoadError = coursesQuery.error || taskPageQuery.error || boardQuery.error;
  if (pageLoadError) return <DataLoadError error={pageLoadError} onRetry={() => { void coursesQuery.refetch(); void taskPageQuery.refetch(); void boardQuery.refetch(); }} />;

  if (coursesQuery.isLoading || taskPageQuery.isLoading || boardQuery.isLoading) {
    return <TablePageSkeleton />;
  }

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', marginBottom: 24, gap: 16, flexWrap: 'wrap' }}>
        <div>
          <Title level={3} style={{ margin: 0 }}>相似度看板</Title>
          <Text type="secondary">聚焦同一份作业下的学生两两相似度，支持按课程、任务、状态筛选并直接进入片段对照审查。</Text>
        </div>
      </div>

      {submissionId ? (
        <Alert
          type="info"
          showIcon
          style={{ marginBottom: 16 }}
          message="当前仅查看指定提交相关的相似对"
          description={(
            <Space wrap>
              <Text type="secondary">submission #{submissionId}</Text>
              <Button
                size="small"
                onClick={() => {
                  setSubmissionId(undefined);
                  setPage(1);
                }}
              >
                清除限定
              </Button>
            </Space>
          )}
        />
      ) : null}

      <Space wrap style={{ marginBottom: 16 }}>
        <Select
          allowClear
          placeholder="筛选课程"
          style={{ width: 220 }}
          value={courseId}
          options={courses.map((course) => ({ value: course.id, label: course.name }))}
          onChange={(value) => {
            setCourseId(value);
            setPage(1);
          }}
        />
        <Select
          allowClear
          placeholder="筛选任务"
          style={{ width: 280 }}
          value={taskId}
          options={taskOptions.map((task) => ({ value: task.id, label: task.title }))}
          onChange={(value) => {
            setTaskId(value);
            setPage(1);
          }}
        />
        <Select
          allowClear
          placeholder="相似度等级"
          style={{ width: 180 }}
          value={severity}
          options={[
            { value: Severity.HIGH, label: SEVERITY_LABEL[Severity.HIGH] },
            { value: Severity.MID, label: SEVERITY_LABEL[Severity.MID] },
            { value: Severity.LOW, label: SEVERITY_LABEL[Severity.LOW] },
          ]}
          onChange={(value) => {
            setSeverity(value);
            setPage(1);
          }}
        />
        <Select
          allowClear
          placeholder="审查状态"
          style={{ width: 180 }}
          value={status}
          options={[
            { value: SimilarityPairStatus.PENDING, label: SIMILARITY_STATUS_LABEL[SimilarityPairStatus.PENDING] },
            { value: SimilarityPairStatus.CONFIRMED, label: SIMILARITY_STATUS_LABEL[SimilarityPairStatus.CONFIRMED] },
            { value: SimilarityPairStatus.DISMISSED, label: SIMILARITY_STATUS_LABEL[SimilarityPairStatus.DISMISSED] },
          ]}
          onChange={(value) => {
            setStatus(value);
            setPage(1);
          }}
        />
      </Space>

      <div style={{ display: 'grid', gridTemplateColumns: taskId ? 'minmax(0, 1.6fr) minmax(280px, 0.9fr)' : '1fr', gap: 16 }}>
        <Card title="相似对列表">
          <Table<TeacherSimilarityPairItem>
            loading={boardQuery.isFetching && !boardQuery.isLoading}
            dataSource={rows}
            rowKey="pairId"
            locale={{ emptyText: '当前没有命中的同作业相似对' }}
            onRow={(record) => ({ onClick: () => setActivePairId(record.pairId) })}
            pagination={{
              current: page,
              pageSize,
              total: data?.total || 0,
              showSizeChanger: true,
              onChange: (nextPage, nextPageSize) => {
                setPage(nextPage);
                setPageSize(nextPageSize);
              },
            }}
            columns={columns({
              onOpen: (pairId) => setActivePairId(pairId),
              onOpenSubmission: (id) => nav(`/t/submission/${id}`),
            })}
          />
        </Card>

        {taskId ? (
          <Card title="相似簇摘要" extra={<Text type="secondary">{clusters.length} 个簇</Text>}>
            {clusters.length === 0 ? (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="当前任务没有形成 2 人以上的高相似簇" />
            ) : (
              <div style={{ display: 'grid', gap: 12 }}>
                {clusters.map((cluster) => (
                  <ClusterCard key={cluster.clusterId} cluster={cluster} />
                ))}
              </div>
            )}
          </Card>
        ) : null}
      </div>

      <Drawer
        open={!!activePairId}
        width={760}
        onClose={() => setActivePairId(null)}
        title={detail ? `${detail.leftStudentName} / ${detail.rightStudentName}` : '相似对详情'}
      >
        {!detail ? (
          <div style={{ paddingTop: 40, textAlign: 'center' }}>{detailLoading ? '加载中...' : '未找到详情'}</div>
        ) : (
          <div style={{ display: 'grid', gap: 16 }}>
            <Descriptions bordered size="small" column={2}>
              <Descriptions.Item label="任务">{detail.taskTitle}</Descriptions.Item>
              <Descriptions.Item label="课程">{detail.courseName || '-'}</Descriptions.Item>
              <Descriptions.Item label="相似度">
                <Tag color={severityColor(detail.severity)} bordered={false}>{detail.pairScore} / 100</Tag>
              </Descriptions.Item>
              <Descriptions.Item label="状态">
                <Tag bordered={false}>{SIMILARITY_STATUS_LABEL[detail.status]}</Tag>
              </Descriptions.Item>
              <Descriptions.Item label="共享字数">{detail.sharedChars}</Descriptions.Item>
              <Descriptions.Item label="来源补偿">{String(detail.evidence.compensation ?? 0)}</Descriptions.Item>
              <Descriptions.Item label="指纹分">{detail.fingerprintScore.toFixed(2)}</Descriptions.Item>
              <Descriptions.Item label="覆盖分">{detail.coverageScore.toFixed(2)}</Descriptions.Item>
              <Descriptions.Item label="词汇分">{detail.lexicalScore.toFixed(2)}</Descriptions.Item>
              <Descriptions.Item label="时间差">{detail.evidence.lagMinutes == null ? '-' : `${detail.evidence.lagMinutes} 分钟`}</Descriptions.Item>
            </Descriptions>

            <Space wrap>
              <Button type="primary" onClick={() => actionPair.mutate({ pairId: detail.pairId, action: 'CONFIRM' })} loading={actionPair.isPending}>
                确认相似
              </Button>
              <Button onClick={() => actionPair.mutate({ pairId: detail.pairId, action: 'DISMISS' })} loading={actionPair.isPending}>
                排除
              </Button>
              <Button onClick={() => actionPair.mutate({ pairId: detail.pairId, action: 'RESET' })} loading={actionPair.isPending}>
                重置
              </Button>
              <Button onClick={() => nav(`/t/submission/${detail.leftSubmissionId}`)}>查看左侧提交</Button>
              <Button onClick={() => nav(`/t/submission/${detail.rightSubmissionId}`)}>查看右侧提交</Button>
            </Space>

            <Card size="small" title="证据摘要">
              <Descriptions size="small" column={1}>
                <Descriptions.Item label="高频公共词抑制数">{String(detail.evidence.commonTokenSuppressedCount ?? 0)}</Descriptions.Item>
                <Descriptions.Item label="左侧首次出现">{String(detail.evidence.leftFirstSeenAt ?? '-')}</Descriptions.Item>
                <Descriptions.Item label="右侧首次出现">{String(detail.evidence.rightFirstSeenAt ?? '-')}</Descriptions.Item>
                <Descriptions.Item label="高频关键词">{Array.isArray(detail.evidence.topKeywords) ? detail.evidence.topKeywords.join(' / ') : '-'}</Descriptions.Item>
              </Descriptions>
            </Card>

            <div style={{ display: 'grid', gap: 12 }}>
              {detail.spans.map((span) => (
                <Card
                  key={span.id}
                  size="small"
                  title={`片段 ${span.rankNo}`}
                  extra={<Tag bordered={false}>{span.sourceBias}</Tag>}
                >
                  <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 12 }}>
                    <div>
                      <Text strong>左侧片段</Text>
                      <Paragraph style={{ marginTop: 8, whiteSpace: 'pre-wrap' }}>{span.leftExcerpt}</Paragraph>
                    </div>
                    <div>
                      <Text strong>右侧片段</Text>
                      <Paragraph style={{ marginTop: 8, whiteSpace: 'pre-wrap' }}>{span.rightExcerpt}</Paragraph>
                    </div>
                  </div>
                </Card>
              ))}
            </div>
          </div>
        )}
      </Drawer>
    </div>
  );
}

function columns(args: {
  onOpen: (pairId: string) => void;
  onOpenSubmission: (submissionId: string) => void;
}): ColumnsType<TeacherSimilarityPairItem> {
  return [
    {
      title: '任务 / 学生',
      render: (_, record) => (
        <div>
          <div style={{ fontWeight: 600 }}>{record.taskTitle}</div>
          <Text type="secondary" style={{ fontSize: 12 }}>
            {record.leftStudentName} / {record.rightStudentName}
          </Text>
        </div>
      ),
    },
    {
      title: '相似度',
      dataIndex: 'pairScore',
      width: 110,
      render: (_, record) => (
        <Tag color={severityColor(record.severity)} bordered={false}>
          {record.pairScore} · {SEVERITY_LABEL[record.severity]}
        </Tag>
      ),
    },
    {
      title: '共享字数',
      dataIndex: 'sharedChars',
      width: 100,
    },
    {
      title: '片段摘要',
      render: (_, record) => (
        <Paragraph ellipsis={{ rows: 2 }} style={{ marginBottom: 0 }}>
          {record.topLeftExcerpt || record.topRightExcerpt || '暂无片段摘要'}
        </Paragraph>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 110,
      render: (value: SimilarityPairStatus) => <Tag bordered={false}>{SIMILARITY_STATUS_LABEL[value]}</Tag>,
    },
    {
      title: '更新时间',
      dataIndex: 'updatedAt',
      width: 140,
      render: (value?: string | null) => value ? dayjs(value).format('MM-DD HH:mm') : '-',
    },
    {
      title: '操作',
      width: 190,
      render: (_, record) => (
        <Space size={4}>
          <Button
            type="link"
            onClick={(event) => {
              event.stopPropagation();
              args.onOpen(record.pairId);
            }}
          >
            查看对照
          </Button>
          <Button
            type="link"
            onClick={(event) => {
              event.stopPropagation();
              args.onOpenSubmission(record.leftSubmissionId);
            }}
          >
            左侧提交
          </Button>
        </Space>
      ),
    },
  ];
}

function ClusterCard({ cluster }: { cluster: TeacherSimilarityCluster }) {
  return (
    <div style={{ border: '1px solid var(--border-soft)', borderRadius: 12, padding: 12, background: '#F8FAFC' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12, marginBottom: 8 }}>
        <div>
          <div style={{ fontWeight: 600 }}>{cluster.taskTitle}</div>
          <Text type="secondary" style={{ fontSize: 12 }}>
            {cluster.memberCount} 人 · {cluster.pairCount} 对
          </Text>
        </div>
        <Tag color="red" bordered={false}>{cluster.maxPairScore}</Tag>
      </div>
      <Space wrap size={[6, 6]}>
        {cluster.members.map((member) => (
          <Tag key={member.submissionId} bordered={false}>
            {member.studentName}
          </Tag>
        ))}
      </Space>
    </div>
  );
}

function severityColor(severity: Severity) {
  switch (severity) {
    case Severity.HIGH:
      return 'red';
    case Severity.MID:
      return 'gold';
    default:
      return 'green';
  }
}
