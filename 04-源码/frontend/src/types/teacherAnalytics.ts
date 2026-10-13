export interface TeacherAnalyticsOverview {
  updatedAt: string;
  summary: TeacherAnalyticsSummary;
  trend: TeacherAnalyticsTrendPoint[];
  taskCompletion: TeacherAnalyticsTaskCompletion[];
  scoreDistribution: TeacherAnalyticsScoreBucket[];
  reviewFlow: TeacherAnalyticsReviewFlow;
  integrity: TeacherAnalyticsIntegrity;
  courseComparison: TeacherAnalyticsCourseComparison[];
}

export interface TeacherAnalyticsSummary {
  courseCount: number;
  studentCount: number;
  taskCount: number;
  submissionCount: number;
  reviewBacklogCount: number;
  completionRate: number;
  onTimeRate: number;
  flaggedSubmissionRate: number;
  flaggedStudentRate: number;
  averageScore?: number | null;
  avgRiskScore: number;
  highRiskSubmissionCount: number;
  confirmedIssueCount: number;
  reviewedCount: number;
  aiDeclarationRate: number;
  analysisPendingCount: number;
  analysisFailedCount: number;
}

export interface TeacherAnalyticsTrendPoint {
  label: string;
  submissionCount: number;
  reviewCount: number;
  flaggedCount: number;
  averageScore?: number | null;
  averageRiskScore: number;
}

export interface TeacherAnalyticsTaskCompletion {
  taskId: string;
  title: string;
  courseName: string;
  deadline?: string | null;
  expectedCount: number;
  submittedCount: number;
  inProgressCount: number;
  passedCount: number;
  revisionCount: number;
  completionRate: number;
  averageScore?: number | null;
  averageRiskScore: number;
}

export interface TeacherAnalyticsScoreBucket {
  label: string;
  count: number;
}

export interface TeacherAnalyticsReviewFlow {
  stages: TeacherAnalyticsValueNode[];
  links: Array<{ source: string; target: string; value: number }>;
  revisionRounds: TeacherAnalyticsValueNode[];
  decisions: TeacherAnalyticsValueNode[];
}

export interface TeacherAnalyticsIntegrity {
  riskSeverity: TeacherAnalyticsValueNode[];
  similarityStatus: TeacherAnalyticsValueNode[];
  topRiskRules: TeacherAnalyticsValueNode[];
  aiDeclarations: number;
  aiSourceSubmissions: number;
  unsourcedSubmissionCount: number;
}

export interface TeacherAnalyticsCourseComparison {
  courseId: string;
  name: string;
  term?: string | null;
  studentCount: number;
  taskCount: number;
  submissionCount: number;
  completionRate: number;
  averageScore?: number | null;
  flaggedRate: number;
  reviewBacklogCount: number;
  onTimeRate: number;
  averageRiskScore: number;
}

export interface TeacherAnalyticsValueNode {
  key?: string;
  label: string;
  value: number;
}
