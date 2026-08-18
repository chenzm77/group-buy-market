package com.github.chenzm77.inventory.domain.acl;

/**
 * Order 创建决策只读查询（对账用）。
 * 返回值三种语义：COMMITTED/ABORTED/TRYING；found=false 表示 orderId 无创建流程。
 */
public interface OrderCreationDecisionProvider {

    OrderCreationDecision query(Long orderId);

    class OrderCreationDecision {
        private final boolean found;
        private final String status;
        private final Long leaseUntil;
        private final Long decisionDeadline;

        public OrderCreationDecision(boolean found, String status, Long leaseUntil, Long decisionDeadline) {
            this.found = found;
            this.status = status;
            this.leaseUntil = leaseUntil;
            this.decisionDeadline = decisionDeadline;
        }

        public boolean isFound() {
            return found;
        }

        public String getStatus() {
            return status;
        }

        public Long getLeaseUntil() {
            return leaseUntil;
        }

        public Long getDecisionDeadline() {
            return decisionDeadline;
        }

        public boolean isCommitted() {
            return "COMMITTED".equals(status);
        }

        public boolean isAborted() {
            return "ABORTED".equals(status);
        }
    }
}
