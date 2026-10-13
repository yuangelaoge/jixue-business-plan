import { useEffect, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Alert, Button, Select, Space, Table, Tag, Typography } from 'antd';
import { useNavigate } from 'react-router-dom';
import dayjs from 'dayjs';
import { AnalysisRetryButton } from '@/components/AnalysisRetryButton';
import { teacherApi } from '@/api/teacher.api';
import { TablePageSkeleton } from '@/components/skeletons/PageSkeletons';
import { SEVERITY_LABEL, STATE_LABEL } from '@/constants/copy';
import type { TeacherReviewInboxItem } from '@/types/domain';
import { Severity, SubmissionState } from '@/types/enums';

const { Title, Text } = Typography;

const PAGE_SIZE = 20;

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

function renderRiskScore(record: TeacherReviewInboxItem) {
  if (record.analyzeStatus !== 'DONE' || record.riskScore == null) {
    return <Text type="secondary">{analyzeStatusText(record.analyzeStatus)}</Text>;
  }
  return record.riskScore;
}

function renderRiskSeverity(record: TeacherReviewInboxItem) {
  if (record.analyzeStatus !== 'DONE' || record.riskSeverity == null) {
    return <Tag bordered={false}>{analyzeStatusText(record.analyzeStatus)}</Tag>;
  }
  return (
    <Tag
      color={record.riskSeverity === Severity.HIGH ? 'red' : record.riskSeverity === Severity.MID ? 'gold' : 'green'}
      bordered={false}
    >
      {SEVERITY_LABEL[record.riskSeverity]}
    </Tag>
  );
}

export default function TeacherReviewInboxPage() {
  const nav = useNavigate();
  const [courseId, setCourseId] = useState<string | undefined>();
  const [taskId, setTaskId] = useState<string | undefined>();
  const [state, setState] = useState<SubmissionState | undefined>();
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(PAGE_SIZE);

  const coursesQuery = useQuery({
    queryKey: ['teacher-courses'],
    queryFn: () => teacherApi.listCourses(),
  });
  const taskPageQuery = useQuery({
    queryKey: ['teacher-tasks', 'filters'],
    queryFn: () => teacherApi.listTasks({ page: 1, size: 100 }),
  });
  const inboxQuery = useQuery({
    refetchInterval: 5000,
    queryKey: ['teacher-review-inbox', courseId || '', taskId || '', state || '', page, pageSize],
    queryFn: () => teacherApi.listReviewInbox({
      ...(courseId ? { courseId } : {}),
      ...(taskId ? { taskId } : {}),
      ...(state ? { state } : {}),
      page,
      size: pageSize,
    }),
  });

  const courses = coursesQuery.data ?? [];
  const taskPage = taskPageQuery.data;
  const data = inboxQuery.data;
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

  const rows = data?.records || [];

  if (inboxQuery.error) return <Alert type="error" showIcon message="待复核列表加载失败" description={inboxQuery.error.message} action={<Button onClick={() => void inboxQuery.refetch()}>重试</Button>} />;

  if (coursesQuery.isLoading || taskPageQuery.isLoading || inboxQuery.isLoading) {
    return <TablePageSkeleton />;
  }

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', marginBottom: 24 }}>
        <div>
          <Title level={3} style={{ margin: 0 }}>待复核</Title>
          <Text type="secondary">
            默认展示已提交与复核中的真实工作队列。分析尚未完成的提交会保留在列表里，但不能进入详情页。
          </Text>
        </div>
      </div>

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
          placeholder="状态筛选"
          style={{ width: 180 }}
          value={state}
          options={[
            { value: SubmissionState.SUBMITTED, label: STATE_LABEL[SubmissionState.SUBMITTED] },
            { value: SubmissionState.VALIDATION_REQUIRED, label: STATE_LABEL[SubmissionState.VALIDATION_REQUIRED] },
            { value: SubmissionState.UNDER_REVIEW, label: STATE_LABEL[SubmissionState.UNDER_REVIEW] },
          ]}
          onChange={(value) => {
            setState(value);
            setPage(1);
          }}
        />
      </Space>

      <Table<TeacherReviewInboxItem>
        loading={inboxQuery.isFetching && !inboxQuery.isLoading}
        dataSource={rows}
        rowKey="submissionId"
        locale={{ emptyText: '当前没有待复核提交' }}
        onRow={(record) => ({
          ...(canOpenSubmission(record) ? { onClick: () => nav(`/t/submission/${record.submissionId}`) } : {}),
          style: { cursor: canOpenSubmission(record) ? 'pointer' : 'not-allowed' },
        })}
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
        columns={[
          {
            title: '学生',
            dataIndex: 'studentName',
            render: (_, record) => (
              <div>
                <div style={{ fontWeight: 600 }}>{record.studentName}</div>
                <Text type="secondary" style={{ fontSize: 12 }}>{record.studentId}</Text>
              </div>
            ),
          },
          {
            title: '课程 / 任务',
            render: (_, record) => (
              <div>
                <div style={{ fontWeight: 600 }}>{record.taskTitle}</div>
                <Text type="secondary" style={{ fontSize: 12 }}>{record.courseName || '未关联课程'}</Text>
              </div>
            ),
          },
          {
            title: '状态',
            dataIndex: 'state',
            render: (value: SubmissionState) => <Tag bordered={false}>{STATE_LABEL[value]}</Tag>,
          },
          {
            title: '提交时间',
            dataIndex: 'submittedAt',
            render: (value?: string | null) => value ? dayjs(value).format('MM-DD HH:mm') : '-',
          },
          { title: '字数', dataIndex: 'wordCount', width: 90 },
          {
            title: '风险分',
            dataIndex: 'riskScore',
            width: 100,
            render: (_: number | null, record) => renderRiskScore(record),
          },
          {
            title: '风险等级',
            dataIndex: 'riskSeverity',
            render: (_: Severity | null, record) => renderRiskSeverity(record),
          },
          {
            title: '待处理风险',
            dataIndex: 'pendingRiskCount',
            width: 120,
            render: (value: number) => (
              <Tag color={value > 0 ? 'orange' : 'default'} bordered={false}>
                {value} 项
              </Tag>
            ),
          },
          {
            title: '操作',
            width: 110,
            render: (_, record) => record.analyzeStatus === 'FAILED' ? <AnalysisRetryButton submissionId={record.submissionId} /> : (
              <Button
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
              </Button>
            ),
          },
        ]}
      />
    </div>
  );
}
