package com.github.chenzm77.marketing.domain.acl;

/** Order 创建决策只读查询（对账用） */
public interface OrderCreationDecisionProvider {

    OrderCreationDecision query(Long orderId);

    class OrderCreationDecision {
        private final boolean found;
        private final String status;

        public OrderCreationDecision(boolean found, String status) {
            this.found = found;
            this.status = status;
        }

        public boolean isFound() {
            return found;
        }

        public String getStatus() {
            return status;
        }

        public boolean isCommitted() {
            return "COMMITTED".equals(status);
        }

        public boolean isAborted() {
            return "ABORTED".equals(status);
        }
    }
}
